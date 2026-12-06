package com.medinest.professional.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.ALL_MIGRATIONS
import com.medinest.professional.core.database.DatabaseEncryption
import com.medinest.professional.core.database.DatabaseKeyManager
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.security.BackupPasswordException
import com.medinest.professional.core.security.KeystoreDataKeyProvider
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val name = "backup_restore_test.db"
    private val clock = Clock.systemUTC()
    private val keys = DatabaseKeyManager(SecretStore(ctx, KeystoreDataKeyProvider(ctx)))
    private val store = DocumentStore(ctx, KeystoreDataKeyProvider(ctx))
    private val password = "clinic-backup-2026".toCharArray()

    private fun open(): MediNestDatabase = Room.databaseBuilder(ctx, MediNestDatabase::class.java, name)
        .openHelperFactory(SupportOpenHelperFactory(keys.sqlcipherKey().toByteArray())).addMigrations(*ALL_MIGRATIONS).build()

    private fun backupRepo(db: MediNestDatabase, sessions: SessionManager) =
        BackupRepository(ctx, db, keys, store, db.staffDao(), db.documentDao(), sessions, AuditLogger(db.auditLogDao(), clock), clock, name).apply { iterations = 10_000 }

    private fun png(): ByteArray {
        val b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test fun encryptedBackupRestoresOnACleanInstallation() = runTest {
        DatabaseEncryption.loadLibrary()
        ctx.deleteDatabase(name)
        File(ctx.noBackupFilesDir, "documents").deleteRecursively()

        // ----- Original installation -----
        val sessions = SessionManager(clock, 600_000)
        val db = open()
        val tx = RoomTransactionRunner(db)
        val audit = AuditLogger(db.auditLogDao(), clock)
        val hasher = PasswordHasher(1_000)
        val auth = AuthRepository(db.clinicDao(), db.staffDao(), hasher, sessions, audit, tx, clock, EmptyCoroutineContext)
        val owner = auth.completeInitialSetup(Clinic("", "Backup Clinic", null, null, null, null, "UTC", null), NewStaff("Dr Owner", "own", "pass1234", StaffRole.DOCTOR, true))
        sessions.start(owner)
        val patients = PatientRepository(db.patientDao(), sessions, audit, tx, clock, ZoneOffset.UTC)
        val patientId = (patients.register(PatientDraft(fullName = "Restored Person", dateOfBirth = LocalDate.of(1985, 6, 1)), false) as RegistrationResult.Created).patient.id
        val docs = DocumentRepository(db.documentDao(), db.patientDao(), store, object : DocumentProcessingScheduler { override fun schedule(documentId: String) = Unit }, sessions, audit, tx, clock)
        val original = png()
        val docId = docs.import(patientId, ByteArrayInputStream(original), "image/png", "x.png", "X-ray", DocumentCategory.RADIOLOGY, null, null)
        val oldPath = db.documentDao().get(docId)!!.storagePath

        val out = ByteArrayOutputStream()
        val made = backupRepo(db, sessions).createBackup(out, password.copyOf())
        assertEquals(1, made.patients); assertEquals(1, made.documents)
        val blob = out.toByteArray()
        assertFalse("backup must not contain readable patient data", String(blob, Charsets.ISO_8859_1).contains("Restored Person"))

        try { backupRepo(db, sessions).restore(ByteArrayInputStream(blob), "wrong-password-1".toCharArray()); fail() } catch (e: BackupPasswordException) { }
        assertEquals("failed restore leaves data untouched", 1, db.patientDao().allForClinic(sessions.current()!!.clinicId).size)

        // ----- Clean installation: no database, no documents, nobody signed in -----
        db.close()
        ctx.deleteDatabase(name)
        File(ctx.noBackupFilesDir, "documents").deleteRecursively()
        val fresh = SessionManager(clock, 600_000)
        val empty = open()
        val restorer = backupRepo(empty, fresh)
        assertTrue(restorer.canRestore())
        val restored = restorer.restore(ByteArrayInputStream(blob), password.copyOf())
        assertEquals(1, restored.patients)

        val db2 = open()
        val p = db2.patientDao().getById(patientId)!!
        assertEquals("Restored Person", p.fullName)
        val doc = db2.documentDao().get(docId)!!
        assertNotEquals("documents are re-encrypted under a new file", oldPath, doc.storagePath)
        assertArrayEquals(original, store.read(doc.storagePath, doc.sha256))
        assertTrue(db2.auditLogDao().observeLog("BACKUP_RESTORED", null, 10).first().isNotEmpty())
        val auth2 = AuthRepository(db2.clinicDao(), db2.staffDao(), PasswordHasher(1_000), fresh, AuditLogger(db2.auditLogDao(), clock), RoomTransactionRunner(db2), clock, EmptyCoroutineContext)
        assertTrue(auth2.login("own", "pass1234") is LoginResult.Success)
        db2.close()
        ctx.deleteDatabase(name)
    }
}
