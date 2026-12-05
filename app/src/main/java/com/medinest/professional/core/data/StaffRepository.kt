package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

/** Staff administration. Every call re-checks permissions against the live session (data-layer enforcement). */
@Singleton
class StaffRepository(
    private val staffDao: StaffDao,
    private val hasher: PasswordHasher,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
    private val cpu: CoroutineContext,
) {
    @Inject constructor(
        staffDao: StaffDao, hasher: PasswordHasher, sessions: SessionManager, audit: AuditLogger,
        tx: TransactionRunner, clock: Clock,
    ) : this(staffDao, hasher, sessions, audit, tx, clock, Dispatchers.Default)

    fun observeStaff(): Flow<List<StaffMember>> {
        val s = sessions.require(Permission.MANAGE_STAFF)
        return staffDao.observeByClinic(s.clinicId).map { list -> list.map { it.toModel() } }
    }

    suspend fun createStaff(input: NewStaff): StaffMember {
        val s = sessions.require(Permission.MANAGE_STAFF)
        val fullName = Validators.requireName("fullName", input.fullName)
        val username = Validators.requireUsername(input.username)
        Validators.requirePassword(input.password)
        val hash = withContext(cpu) { hasher.hash(input.password) }
        val id = UUID.randomUUID().toString()
        val entity = AuthRepository.newStaffEntity(
            id, s.clinicId, fullName, username, input.role, input.isAdministrator, hash, clock.millis(), s.staffId,
        )
        tx.run {
            if (staffDao.findByUsername(username) != null) throw ConflictException("Username already exists")
            staffDao.insert(entity)
            audit.log(s.staffId, AuditAction.CREATE, "staff", id)
        }
        return entity.toModel()
    }

    suspend fun setActive(staffId: String, active: Boolean) {
        val s = sessions.require(Permission.MANAGE_STAFF)
        tx.run {
            val target = staffDao.findById(staffId)?.takeIf { it.clinicId == s.clinicId }
                ?: throw ConflictException("Staff member not found")
            if (!active) {
                if (target.id == s.staffId) throw ConflictException("You cannot deactivate your own account")
                if (target.isAdministrator && target.isActive && staffDao.countActiveAdmins(s.clinicId) <= 1) {
                    throw ConflictException("The clinic needs at least one active administrator")
                }
            }
            staffDao.update(target.copy(isActive = active, updatedAt = clock.millis(), updatedBy = s.staffId))
            audit.log(s.staffId, if (active) AuditAction.ACTIVATE else AuditAction.DEACTIVATE, "staff", staffId)
        }
    }

    suspend fun resetPassword(staffId: String, newPassword: String) {
        val s = sessions.require(Permission.MANAGE_STAFF)
        Validators.requirePassword(newPassword)
        val hash = withContext(cpu) { hasher.hash(newPassword) }
        tx.run {
            val target = staffDao.findById(staffId)?.takeIf { it.clinicId == s.clinicId }
                ?: throw ConflictException("Staff member not found")
            staffDao.update(
                target.copy(
                    passwordHash = hash.hashHex, passwordSalt = hash.saltHex, hashIterations = hash.iterations,
                    failedAttempts = 0, lockedUntil = null, updatedAt = clock.millis(), updatedBy = s.staffId,
                ),
            )
            audit.log(s.staffId, AuditAction.PASSWORD_RESET, "staff", staffId)
        }
    }
}

@Singleton
class ClinicRepository @Inject constructor(
    private val clinicDao: ClinicDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    /** Any signed-in staff member may read clinic details (shown on documents and the header). */
    fun observeClinic(clinicId: String): Flow<Clinic?> = clinicDao.observeById(clinicId).map { it?.toModel() }

    suspend fun updateClinic(input: Clinic) {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        if (input.id != s.clinicId) throw ConflictException("Clinic not found")
        val name = Validators.requireName("clinicName", input.name)
        val tz = Validators.requireTimezone(input.timezone)
        val email = Validators.optionalEmail(input.email)
        val phone = Validators.optionalPhone(input.phone)
        tx.run {
            val current = clinicDao.getById(input.id) ?: throw ConflictException("Clinic not found")
            clinicDao.update(
                current.copy(
                    name = name, address = Validators.optionalText(input.address), phone = phone, email = email,
                    workingHours = Validators.optionalText(input.workingHours), timezone = tz,
                    practitionerInfo = Validators.optionalText(input.practitionerInfo),
                    updatedAt = clock.millis(), updatedBy = s.staffId,
                ),
            )
            audit.log(s.staffId, AuditAction.UPDATE, "clinic", input.id)
        }
    }
}

internal fun StaffUserEntity.toModel() =
    StaffMember(id, fullName, username, StaffRole.valueOf(role), isAdministrator, isActive)

internal fun ClinicEntity.toModel() =
    Clinic(id, name, address, phone, email, workingHours, timezone, practitionerInfo)
