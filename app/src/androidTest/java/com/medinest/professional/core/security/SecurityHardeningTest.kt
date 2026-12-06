package com.medinest.professional.core.security

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.data.AuditLogger
import com.medinest.professional.core.data.AuditRepository
import com.medinest.professional.core.data.RoomTransactionRunner
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock

@RunWith(AndroidJUnit4::class)
class SecurityHardeningTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun vaultEncryptsIsolatesAndDeletesCredentials() {
        val vault = TinkCredentialVault(ctx)
        val a = CredentialRef("clinic-a", "staff-1", "openrouter")
        val b = CredentialRef("clinic-b", "staff-1", "openrouter")
        val secret = "sk-or-v1-TEST-NOT-A-REAL-KEY-1234567890"
        vault.put(a, secret)
        assertEquals(secret, vault.get(a))
        assertNull("another clinic cannot read it", vault.get(b))
        val stored = File(ctx.noBackupFilesDir, "vault").listFiles()!!.map { String(it.readBytes(), Charsets.ISO_8859_1) }
        assertFalse("no plaintext on disk", stored.any { it.contains("TEST-NOT-A-REAL-KEY") })
        // A ciphertext moved into another slot must not decrypt (associated data binds clinic, owner and provider).
        File(ctx.noBackupFilesDir, "vault/" + b.fileName).writeBytes(File(ctx.noBackupFilesDir, "vault/" + a.fileName).readBytes())
        assertNull(vault.get(b))
        vault.delete(a); vault.delete(b)
        assertNull(vault.get(a))
    }

    @Test fun auditChainDetectsEditedEntries() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, MediNestDatabase::class.java).build()
        val clock = Clock.systemUTC()
        val logger = AuditLogger(db.auditLogDao(), clock, RoomTransactionRunner(db))
        repeat(5) { logger.log("s1", "VIEW", "patient", "p$it") }
        val sessions = SessionManager(clock, 600_000).apply { start(Session("s1", "c1", "Admin", "adm", StaffRole.ADMINISTRATOR, true)) }
        val repo = AuditRepository(db.auditLogDao(), sessions)
        val ok = repo.verify()
        assertTrue(ok.ok); assertEquals(5, ok.checked)
        db.openHelper.writableDatabase.execSQL("UPDATE audit_logs SET entity_id = 'other' WHERE entity_id = 'p2'")
        assertFalse("edit is detected", repo.verify().ok)
        db.close()
    }
}
