package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalType
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class ClinicalRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var clinical: ClinicalRepository
    private lateinit var drA: Session
    private lateinit var drB: Session
    private lateinit var nurse: Session
    private lateinit var assistant: Session
    private lateinit var patientId: String

    private suspend inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("expected ${T::class.simpleName}") } catch (e: Throwable) { assertTrue("got $e", e is T) }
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
        clinical = ClinicalRepository(db.clinicalDao(), db.patientDao(), sessions, audit, tx, clock)

        val admin = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Admin", "admin", "pass1234", StaffRole.ADMINISTRATOR, true))
        fun s(m: StaffMember) = Session(m.id, admin.clinicId, m.fullName, m.username, m.role, false)
        drA = s(staff.createStaff(NewStaff("Dr A", "dra", "pass1234", StaffRole.DOCTOR, false)))
        drB = s(staff.createStaff(NewStaff("Dr B", "drb", "pass1234", StaffRole.DOCTOR, false)))
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        assistant = s(staff.createStaff(NewStaff("MA", "maa", "pass1234", StaffRole.MEDICAL_ASSISTANT, false)))
        sessions.start(admin)
        val r = patients.register(PatientDraft(fullName = "Adult Patient", dateOfBirth = LocalDate.of(1985, 3, 3), responsibleStaffId = drA.staffId), false)
        patientId = (r as RegistrationResult.Created).patient.id
        sessions.start(admin)
        patients.grantDoctorAccess(patientId, drB.staffId)
    }

    @After fun tearDown() = db.close()

    @Test fun finalizedConsultationsChangeOnlyThroughAuditedAmendments() = runTest {
        sessions.start(drA)
        val id = clinical.startEncounter(patientId)
        fails<ValidationException> { clinical.finalize(id, EncounterContent()) }
        clinical.saveDraft(id, EncounterContent(chiefComplaint = "Cough", assessment = "Viral URTI"))
        clinical.finalize(id, EncounterContent(chiefComplaint = "Cough", assessment = "Viral URTI", followUpDate = LocalDate.now().plusDays(7)))
        fails<ConflictException> { clinical.saveDraft(id, EncounterContent(chiefComplaint = "Silently changed")) }

        sessions.start(drB)
        fails<ValidationException> { clinical.amend(id, EncounterContent(chiefComplaint = "Cough", assessment = "Bronchitis"), " ") }
        clinical.amend(id, EncounterContent(chiefComplaint = "Cough", assessment = "Acute bronchitis", followUpDate = LocalDate.now().plusDays(7)), "Reviewed X-ray")
        val e = clinical.observeEncounter(id).first()!!
        assertEquals(EncounterStatus.FINALIZED, e.status)
        assertEquals("Acute bronchitis", e.content.assessment)
        assertEquals(2, e.version)
        val a = clinical.observeAmendments(id).first().single()
        assertEquals("Viral URTI", a.oldValue)
        assertEquals("Dr B", a.byName)
        assertEquals("Reviewed X-ray", a.reason)
        assertEquals(1, clinical.observePendingFollowUps(LocalDate.now()).first())
    }

    @Test fun draftsBelongToTheirAuthor() = runTest {
        sessions.start(drA)
        val id = clinical.startEncounter(patientId)
        sessions.start(drB)
        fails<ConflictException> { clinical.saveDraft(id, EncounterContent(chiefComplaint = "x")) }
        fails<ConflictException> { clinical.addDiagnosis(id, "Flu", null, DiagnosisCertainty.PROVISIONAL, true, null) }
    }

    @Test fun diagnosesOnFinalizedConsultationsNeedReasonAndAreNeverDeleted() = runTest {
        sessions.start(drA)
        val id = clinical.startEncounter(patientId)
        clinical.addDiagnosis(id, "Influenza", "J11", DiagnosisCertainty.PROVISIONAL, true, null)
        clinical.finalize(id, EncounterContent(chiefComplaint = "Fever"))
        fails<ValidationException> { clinical.addDiagnosis(id, "Otitis media", null, DiagnosisCertainty.CONFIRMED, false, null) }
        clinical.addDiagnosis(id, "Otitis media", null, DiagnosisCertainty.CONFIRMED, false, "Found on re-examination")
        val flu = clinical.observeDiagnoses(id).first().first { it.description == "Influenza" }
        clinical.markDiagnosisInError(flu.id, "Rapid test negative")
        val all = clinical.observeDiagnoses(id).first()
        assertEquals(2, all.size)
        assertTrue(all.first { it.id == flu.id }.enteredInError)
        assertEquals(2, clinical.observeAmendments(id).first().size)
    }

    @Test fun rolesAreEnforced() = runTest {
        sessions.start(nurse)
        fails<AccessDeniedException> { clinical.startEncounter(patientId) }
        clinical.recordVitals(patientId, listOf(VitalInput(VitalType.HEART_RATE, "72")), Instant.now(), null)

        sessions.start(assistant)
        clinical.recordVitals(patientId, listOf(VitalInput(VitalType.BLOOD_PRESSURE, "120", "80")), Instant.now(), null)
        assertEquals(2, clinical.observeVitals(patientId).first().size)
        fails<AccessDeniedException> { clinical.observeEncounters(patientId).first() }
    }

    @Test fun implausibleVitalsAreRejectedWithoutPartialSaves() = runTest {
        sessions.start(nurse)
        fails<ValidationException> {
            clinical.recordVitals(patientId, listOf(VitalInput(VitalType.HEART_RATE, "80"), VitalInput(VitalType.TEMPERATURE, "98.6")), Instant.now(), null)
        }
        assertEquals(0, clinical.observeVitals(patientId).first().size)
        clinical.recordVitals(patientId, listOf(VitalInput(VitalType.WEIGHT, "70")), Instant.now(), null)
        val v = clinical.observeVitals(patientId).first().single()
        clinical.markVitalInError(v.id)
        assertEquals(0, clinical.observeVitals(patientId).first().size)
    }
}
