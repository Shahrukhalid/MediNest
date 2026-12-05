package com.medinest.professional.core.data

import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.testing.DirectTransactions
import com.medinest.professional.testing.FakeAuditLogDao
import com.medinest.professional.testing.FakeClinicDao
import com.medinest.professional.testing.FakeStaffDao
import com.medinest.professional.testing.MutableClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

class AuthAndStaffRepositoryTest {
    private val clock = MutableClock()
    private val clinics = FakeClinicDao()
    private val staff = FakeStaffDao()
    private val auditDao = FakeAuditLogDao()
    private val audit = AuditLogger(auditDao, clock)
    private val hasher = PasswordHasher(iterations = 1_000)
    private val sessions = SessionManager(clock, 300_000)
    private val auth = AuthRepository(clinics, staff, hasher, sessions, audit, DirectTransactions, clock, EmptyCoroutineContext)
    private val staffRepo = StaffRepository(staff, hasher, sessions, audit, DirectTransactions, clock, EmptyCoroutineContext)

    private val clinic = Clinic("", "Sunrise Clinic", null, "+92 300 1234567", null, null, "Asia/Karachi", null)
    private val admin = NewStaff("Dr Test", "DrTest", "secret123", StaffRole.DOCTOR, isAdministrator = false)

    private suspend fun <T> assertThrowsAsync(type: Class<out Throwable>, block: suspend () -> T) {
        try { block(); fail("Expected ${type.simpleName}") } catch (e: Throwable) { assertTrue("Got $e", type.isInstance(e)) }
    }

    @Test fun setupCreatesClinicAdminAndSession() = runTest {
        assertFalse(auth.isSetupComplete.first())
        val s = auth.completeInitialSetup(clinic, admin)
        assertTrue(auth.isSetupComplete.first())
        assertTrue("first account always gets admin rights", s.isAdministrator)
        assertEquals("drtest", s.username)
        assertEquals(s, sessions.current())
        assertEquals(1, clinics.rows.value.size)
        assertTrue(staff.rows.value.values.none { it.passwordHash.contains("secret123") })
        assertEquals("SETUP", auditDao.entries.value.single().action)
    }

    @Test fun setupRunsOnlyOnce() = runTest {
        auth.completeInitialSetup(clinic, admin)
        assertThrowsAsync(ConflictException::class.java) { auth.completeInitialSetup(clinic, admin.copy(username = "other")) }
    }

    @Test fun setupValidatesInput() = runTest {
        assertThrowsAsync(ValidationException::class.java) { auth.completeInitialSetup(clinic.copy(timezone = "Mars/Base"), admin) }
        assertThrowsAsync(ValidationException::class.java) { auth.completeInitialSetup(clinic, admin.copy(password = "short1")) }
        assertEquals(0, staff.rows.value.size)
    }

    @Test fun loginSucceedsAndFailsGenerically() = runTest {
        auth.completeInitialSetup(clinic, admin)
        sessions.lock()
        assertEquals(LoginResult.InvalidCredentials, auth.login("drtest", "wrong-pass1"))
        assertEquals(LoginResult.InvalidCredentials, auth.login("nobody", "secret123"))
        assertTrue(auth.login("  DrTest ", "secret123") is LoginResult.Success)
        assertEquals(0, staff.findByUsername("drtest")!!.failedAttempts)
    }

    @Test fun locksOutAfterRepeatedFailures() = runTest {
        auth.completeInitialSetup(clinic, admin)
        sessions.lock()
        repeat(AuthRepository.FREE_ATTEMPTS - 1) { assertEquals(LoginResult.InvalidCredentials, auth.login("drtest", "bad")) }
        assertTrue(auth.login("drtest", "bad") is LoginResult.LockedOut)
        assertTrue("correct password is refused while locked", auth.login("drtest", "secret123") is LoginResult.LockedOut)
        clock.now += 31_000
        assertTrue(auth.login("drtest", "secret123") is LoginResult.Success)
    }

    @Test fun adminManagesStaffAndNonAdminCannot() = runTest {
        auth.completeInitialSetup(clinic, admin)
        val rec = staffRepo.createStaff(NewStaff("Rita", "rita", "desk1234", StaffRole.RECEPTIONIST, false))
        assertThrowsAsync(ConflictException::class.java) { staffRepo.createStaff(NewStaff("Rita 2", "RITA", "desk1234", StaffRole.NURSE, false)) }

        sessions.lock()
        assertTrue(auth.login("rita", "desk1234") is LoginResult.Success)
        assertThrowsAsync(AccessDeniedException::class.java) { staffRepo.createStaff(NewStaff("X", "xx1", "abcd1234", StaffRole.NURSE, false)) }
        assertThrowsAsync(AccessDeniedException::class.java) { staffRepo.setActive(rec.id, false) }

        sessions.lock()
        auth.login("drtest", "secret123")
        staffRepo.setActive(rec.id, false)
        sessions.lock()
        assertEquals(LoginResult.Inactive, auth.login("rita", "desk1234"))
        assertNull(sessions.current())
    }

    @Test fun cannotRemoveLastAdminOrSelf() = runTest {
        val s = auth.completeInitialSetup(clinic, admin)
        assertThrowsAsync(ConflictException::class.java) { staffRepo.setActive(s.staffId, false) }
        val other = staffRepo.createStaff(NewStaff("Ann", "ann", "abcd1234", StaffRole.ADMINISTRATOR, true))
        staffRepo.setActive(other.id, false)
        assertFalse(staff.findById(other.id)!!.isActive)
    }

    @Test fun passwordResetClearsLockout() = runTest {
        auth.completeInitialSetup(clinic, admin)
        val n = staffRepo.createStaff(NewStaff("Nina", "nina", "abcd1234", StaffRole.NURSE, false))
        val admSession = sessions.current()!!
        sessions.lock()
        repeat(AuthRepository.FREE_ATTEMPTS) { auth.login("nina", "nope") }
        sessions.start(admSession)
        staffRepo.resetPassword(n.id, "fresh5678")
        sessions.lock()
        assertTrue(auth.login("nina", "fresh5678") is LoginResult.Success)
    }
}
