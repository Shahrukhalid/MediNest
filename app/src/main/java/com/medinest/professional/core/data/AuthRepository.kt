package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.PasswordHash
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

sealed interface LoginResult {
    data class Success(val session: Session) : LoginResult
    data object InvalidCredentials : LoginResult
    data object Inactive : LoginResult
    data class LockedOut(val untilEpochMs: Long) : LoginResult
}

@Singleton
class AuthRepository(
    private val clinicDao: ClinicDao,
    private val staffDao: StaffDao,
    private val hasher: PasswordHasher,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
    private val cpu: CoroutineContext,
) {
    @Inject constructor(
        clinicDao: ClinicDao, staffDao: StaffDao, hasher: PasswordHasher, sessions: SessionManager,
        audit: AuditLogger, tx: TransactionRunner, clock: Clock,
    ) : this(clinicDao, staffDao, hasher, sessions, audit, tx, clock, Dispatchers.Default)

    val isSetupComplete: Flow<Boolean> = staffDao.observeCount().map { it > 0 }.distinctUntilChanged()

    /** First-run only: creates the clinic and its first administrator atomically, then signs in. */
    suspend fun completeInitialSetup(clinic: Clinic, admin: NewStaff): Session {
        val name = Validators.requireName("clinicName", clinic.name)
        val tz = Validators.requireTimezone(clinic.timezone)
        val email = Validators.optionalEmail(clinic.email)
        val phone = Validators.optionalPhone(clinic.phone)
        val fullName = Validators.requireName("fullName", admin.fullName)
        val username = Validators.requireUsername(admin.username)
        Validators.requirePassword(admin.password)
        val hash = withContext(cpu) { hasher.hash(admin.password) }
        val now = clock.millis()
        val clinicId = UUID.randomUUID().toString()
        val staffId = UUID.randomUUID().toString()

        tx.run {
            if (staffDao.count() > 0) throw ConflictException("Setup has already been completed")
            clinicDao.insert(
                ClinicEntity(
                    clinicId, name, Validators.optionalText(clinic.address), phone, email,
                    Validators.optionalText(clinic.workingHours), tz, null,
                    Validators.optionalText(clinic.practitionerInfo), now, now, staffId,
                ),
            )
            staffDao.insert(newStaffEntity(staffId, clinicId, fullName, username, admin.role, true, hash, now, null))
            audit.log(staffId, AuditAction.SETUP, "clinic", clinicId)
        }
        val session = Session(staffId, clinicId, fullName, username, admin.role, true)
        sessions.start(session)
        return session
    }

    suspend fun login(rawUsername: String, password: String): LoginResult {
        val username = Validators.normalizeUsername(rawUsername)
        val user = staffDao.findByUsername(username)
        if (user == null) {
            // Spend the same time as a real check so response timing does not reveal valid usernames.
            withContext(cpu) { hasher.hash(password) }
            return LoginResult.InvalidCredentials
        }
        val now = clock.millis()
        user.lockedUntil?.let { if (it > now) return LoginResult.LockedOut(it) }

        val stored = PasswordHash(user.passwordHash, user.passwordSalt, user.hashIterations)
        val ok = withContext(cpu) { hasher.verify(password, stored) }
        if (!ok) {
            val attempts = user.failedAttempts + 1
            val lockedUntil = lockoutUntil(attempts, now)
            staffDao.update(user.copy(failedAttempts = attempts, lockedUntil = lockedUntil))
            audit.log(user.id, AuditAction.LOGIN_FAILED, "staff", user.id)
            return lockedUntil?.let { LoginResult.LockedOut(it) } ?: LoginResult.InvalidCredentials
        }
        if (!user.isActive) return LoginResult.Inactive

        val rehashed = if (hasher.needsRehash(stored)) withContext(cpu) { hasher.hash(password) } else null
        staffDao.update(
            user.copy(
                failedAttempts = 0, lockedUntil = null,
                passwordHash = rehashed?.hashHex ?: user.passwordHash,
                passwordSalt = rehashed?.saltHex ?: user.passwordSalt,
                hashIterations = rehashed?.iterations ?: user.hashIterations,
            ),
        )
        audit.log(user.id, AuditAction.LOGIN, "staff", user.id)
        val session = Session(user.id, user.clinicId, user.fullName, user.username, StaffRole.valueOf(user.role), user.isAdministrator)
        sessions.start(session)
        return LoginResult.Success(session)
    }

    suspend fun logout() {
        val s = sessions.current() ?: return
        audit.log(s.staffId, AuditAction.LOGOUT, "staff", s.staffId)
        sessions.signOut()
    }

    /**
     * Resumes a session locked on this device after a successful BIOMETRIC_STRONG check by the system prompt.
     * Only an in-memory locked session can be resumed, and only while the account is still active.
     */
    suspend fun resumeWithBiometric(): Boolean {
        val s = sessions.resumable() ?: return false
        val user = staffDao.findById(s.staffId)
        if (user == null || !user.isActive) { sessions.signOut(); return false }
        sessions.resume(s)
        audit.log(s.staffId, "BIOMETRIC_UNLOCK", "staff", s.staffId)
        return true
    }

    companion object {
        const val FREE_ATTEMPTS = 5
        private const val BASE_LOCK_MS = 30_000L
        private const val MAX_LOCK_MS = 15 * 60_000L

        /** 5 free attempts, then 30 s doubling per further failure, capped at 15 min. */
        fun lockoutUntil(failedAttempts: Int, now: Long): Long? {
            if (failedAttempts < FREE_ATTEMPTS) return null
            val exp = (failedAttempts - FREE_ATTEMPTS).coerceAtMost(10)
            return now + (BASE_LOCK_MS shl exp).coerceAtMost(MAX_LOCK_MS)
        }

        internal fun newStaffEntity(
            id: String, clinicId: String, fullName: String, username: String, role: StaffRole,
            isAdmin: Boolean, hash: PasswordHash, now: Long, createdBy: String?,
        ) = StaffUserEntity(
            id, clinicId, fullName, username, role.name, isAdmin, hash.hashHex, hash.saltHex, hash.iterations,
            isActive = true, failedAttempts = 0, lockedUntil = null, createdAt = now, createdBy = createdBy,
            updatedAt = now, updatedBy = createdBy,
        )
    }
}
