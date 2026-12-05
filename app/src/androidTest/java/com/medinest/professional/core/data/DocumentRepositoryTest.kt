package com.medinest.professional.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.files.OcrEngine
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.LabMath
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.OcrStatus
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.KeystoreDataKeyProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.core.security.PasswordHasher
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/** Real Keystore-backed encryption, real Room, fake OCR text (the ML Kit engine itself is exercised by the app). */
@RunWith(AndroidJUnit4::class)
class DocumentRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var docs: DocumentRepository
    private lateinit var processor: DocumentProcessor
    private lateinit var store: DocumentStore
    private val scheduled = mutableListOf<String>()
    private lateinit var doctor: Session
    private lateinit var reception: Session
    private lateinit var assistant: Session
    private lateinit var patientId: String
    private var ocrText = "Haemoglobin 11.2 g/dL 13.0 - 17.0 L\nPatient Name Test 34\nWBC 7.5 x10^9/L (4.0-11.0)"

    private suspend inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("expected ${T::class.simpleName}") } catch (e: Throwable) { assertTrue("got $e", e is T) }
    }

    private fun png(): ByteArray {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Before fun setUp() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, MediNestDatabase::class.java).build()
        val clock = Clock.systemUTC()
        sessions = SessionManager(clock, 600_000)
        val tx = RoomTransactionRunner(db)
        val audit = AuditLogger(db.auditLogDao(), clock)
        val hasher = PasswordHasher(1_000)
        val auth = AuthRepository(db.clinicDao(), db.staffDao(), hasher, sessions, audit, tx, clock, EmptyCoroutineContext)
        val staff = StaffRepository(db.staffDao(), hasher, sessions, audit, tx, clock, EmptyCoroutineContext)
        val patients = PatientRepository(db.patientDao(), sessions, audit, tx, clock, ZoneOffset.UTC)
        store = DocumentStore(ctx, KeystoreDataKeyProvider(ctx))
        val ocr = object : OcrEngine { override suspend fun recognize(bitmap: Bitmap) = ocrText }
        processor = DocumentProcessor(db.documentDao(), store, ocr, audit, clock)
        docs = DocumentRepository(
            db.documentDao(), db.patientDao(), store, object : DocumentProcessingScheduler { override fun schedule(documentId: String) { scheduled += documentId } },
            sessions, audit, tx, clock,
        )
        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        assistant = s(staff.createStaff(NewStaff("MA", "maa", "pass1234", StaffRole.MEDICAL_ASSISTANT, false)))
        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Lab Patient", dateOfBirth = LocalDate.of(1980, 1, 1)), false) as RegistrationResult.Created).patient.id
    }

    @After fun tearDown() = db.close()

    @Test fun documentsAreEncryptedAtRestAndOriginalIsPreserved() = runTest {
        sessions.start(doctor)
        val original = png()
        val id = docs.import(patientId, ByteArrayInputStream(original), "image/png", "cbc.png", "CBC March", DocumentCategory.LAB_CBC, LocalDate.of(2026, 3, 1), null)
        assertEquals(listOf(id), scheduled)
        val entity = db.documentDao().get(id)!!
        val raw = store.rawFile(entity.storagePath).readBytes()
        assertFalse("PNG signature must not be visible on disk", String(raw, Charsets.ISO_8859_1).contains("PNG"))
        assertArrayEquals(original, docs.openOriginal(id))
        fails<ValidationException> { docs.import(patientId, ByteArrayInputStream(original), "application/zip", "x.zip", "x", DocumentCategory.OTHER, null, null) }
    }

    @Test fun extractionThenVerificationThenComparison() = runTest {
        sessions.start(doctor)
        val id = docs.import(patientId, ByteArrayInputStream(png()), "image/png", null, "CBC", DocumentCategory.LAB_CBC, LocalDate.of(2026, 3, 1), null)
        processor.extractText(id)
        val d = docs.observeDocument(id).first()!!
        assertEquals(OcrStatus.DONE, d.ocrStatus)
        assertEquals(1, docs.observeText(id).first().size)
        assertEquals(1, docs.observeDocuments(patientId, null, "haemoglobin").first().size)

        val first = docs.createLabReport(patientId, id, LocalDate.of(2026, 3, 1), "City Lab", DocumentCategory.LAB_CBC)
        val candidates = docs.observeResults(first).first()
        assertEquals(listOf("Haemoglobin", "WBC"), candidates.map { it.testName })
        fails<ValidationException> { docs.saveResults(first, candidates + candidates.first().copy(valueText = ""), verify = true) }
        docs.saveResults(first, candidates, verify = true)
        assertEquals(LabReportStatus.VERIFIED, docs.observeLabReport(first).first()!!.status)
        fails<ConflictException> { docs.saveResults(first, candidates, verify = false) }

        val second = docs.createLabReport(patientId, null, LocalDate.of(2026, 6, 1), null, DocumentCategory.LAB_CBC)
        val hb = candidates.first().copy(id = null, valueText = "12.6")
        docs.saveResults(second, listOf(hb), verify = true)
        val prev = docs.previousResults(second)
        val now = docs.observeResults(second).first().single()
        val change = LabMath.change(now, prev.getValue("haemoglobin").first, prev.getValue("haemoglobin").second)!!
        assertEquals(1.4, change.delta, 1e-9)
    }

    @Test fun rolePermissions() = runTest {
        sessions.start(assistant)
        val id = docs.import(patientId, ByteArrayInputStream(png()), "image/png", null, "Referral", DocumentCategory.DOCTOR_NOTE, null, null)
        fails<AccessDeniedException> { docs.openOriginal(id) }
        sessions.start(reception)
        fails<AccessDeniedException> { docs.import(patientId, ByteArrayInputStream(png()), "image/png", null, "x", DocumentCategory.OTHER, null, null) }
        fails<AccessDeniedException> { docs.observeDocuments(patientId, null, "").first() }
        fails<AccessDeniedException> { docs.createLabReport(patientId, null, LocalDate.now(), null, DocumentCategory.LAB_BLOOD) }
    }
}
