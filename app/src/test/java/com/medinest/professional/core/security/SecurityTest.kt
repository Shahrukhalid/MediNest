package com.medinest.professional.core.security

import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.RolePolicy
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.testing.MutableClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {
    private val hasher = PasswordHasher(iterations = 1_000)

    @Test fun verifiesCorrectPasswordOnly() {
        val h = hasher.hash("correct horse 1")
        assertTrue(hasher.verify("correct horse 1", h))
        assertFalse(hasher.verify("correct horse 2", h))
    }

    @Test fun usesRandomSalt() {
        assertNotEquals(hasher.hash("same pass 1").hashHex, hasher.hash("same pass 1").hashHex)
    }

    @Test fun flagsWeakIterationsForRehash() {
        val old = PasswordHasher(iterations = 500).hash("abc12345")
        assertTrue(hasher.needsRehash(old))
        assertTrue(hasher.verify("abc12345", old))
    }
}

class RolePolicyTest {
    @Test fun receptionistHasNoClinicalNoteAccess() {
        val p = RolePolicy.permissionsFor(StaffRole.RECEPTIONIST, isAdministrator = false)
        assertFalse(Permission.VIEW_CLINICAL_NOTES in p)
        assertFalse(Permission.WRITE_CLINICAL_NOTES in p)
        assertFalse(Permission.PRESCRIBE in p)
        assertTrue(Permission.MANAGE_APPOINTMENTS in p)
    }

    @Test fun onlyDoctorsPrescribe() {
        StaffRole.entries.forEach { r ->
            assertEquals(r == StaffRole.DOCTOR, Permission.PRESCRIBE in RolePolicy.permissionsFor(r, true))
        }
    }

    @Test fun adminRightsAddManagementWithoutClinicalAccess() {
        val p = RolePolicy.permissionsFor(StaffRole.NURSE, isAdministrator = true)
        assertTrue(Permission.MANAGE_STAFF in p)
        assertFalse(Permission.PRESCRIBE in p)
        assertFalse(Permission.MANAGE_STAFF in RolePolicy.permissionsFor(StaffRole.DOCTOR, false))
    }
}

class SessionManagerTest {
    private val clock = MutableClock()
    private val sessions = SessionManager(clock, timeoutMs = 60_000)
    private val nurse = Session("s1", "c1", "Nora", "nora", StaffRole.NURSE, false)

    @Test fun locksAfterIdleTimeoutOnly() {
        sessions.start(nurse)
        clock.now += 59_000
        assertFalse(sessions.lockIfIdle())
        sessions.touch()
        clock.now += 59_000
        assertFalse(sessions.lockIfIdle())
        clock.now += 2_000
        assertTrue(sessions.lockIfIdle())
        assertNull(sessions.current())
        assertEquals("nora", sessions.lastUsername)
    }

    @Test fun lockedSessionCanBeResumedUntilSignOutOrExpiry() {
        sessions.start(nurse)
        sessions.lock()
        assertEquals(nurse, sessions.resumable())
        sessions.resume(nurse)
        assertEquals(nurse, sessions.current())
        assertNull(sessions.resumable())
        sessions.lock()
        sessions.signOut()
        assertNull(sessions.resumable())
        sessions.start(nurse); sessions.lock()
        clock.now += SessionManager.MAX_RESUME_MS + 1
        assertNull(sessions.resumable())
    }

    @Test(expected = AccessDeniedException::class)
    fun requireRejectsMissingPermission() {
        sessions.start(nurse)
        sessions.require(Permission.MANAGE_STAFF)
    }

    @Test(expected = AccessDeniedException::class)
    fun requireRejectsWhenLocked() {
        sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
    }
}
