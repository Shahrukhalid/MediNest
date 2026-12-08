package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.CaregiverLinkInput
import com.medinest.professional.core.model.ChronicMetricInput
import com.medinest.professional.core.model.ChronicMetricName
import com.medinest.professional.core.model.ChronicTargetInput
import com.medinest.professional.core.model.ChronicConditionType
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ClinicVisitStage
import com.medinest.professional.core.model.FamilyRelationRole
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PreventiveInput
import com.medinest.professional.core.model.PreventiveKind
import com.medinest.professional.core.model.PreventiveStatus
import com.medinest.professional.core.model.ReferralInput
import com.medinest.professional.core.model.ReferralPriority
import com.medinest.professional.core.model.ReferralStatus
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.RehabExerciseInput
import com.medinest.professional.core.model.RehabPlanInput
import com.medinest.professional.core.model.RehabPlanStatus
import com.medinest.professional.core.model.RehabSessionInput
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.TriageAcuity
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class ClinicalProgramsRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var programs: ClinicalProgramsRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var reception: Session
    private lateinit var patientId: String
    private lateinit var urgentPatientId: String

    private suspend inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("Expected ${T::class.simpleName}") } catch (e: Throwable) { assertTrue("Got $e", e is T) }
    }

    @Before
    fun setUp() = runTest {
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
        programs = ClinicalProgramsRepository(db.clinicalProgramsDao(), db.patientDao(), sessions, audit, tx, clock)

        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))

        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Chronic Care Patient", dateOfBirth = LocalDate.of(1980, 5, 12), sex = Sex.MALE), false) as RegistrationResult.Created).patient.id
        urgentPatientId = (patients.register(PatientDraft(fullName = "Acute Triage Patient", dateOfBirth = LocalDate.of(1972, 8, 1), sex = Sex.FEMALE), false) as RegistrationResult.Created).patient.id
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun chronicTargetsRequireClinicianApprovalAndRbac() = runTest {
        sessions.start(nurse)
        val draftTargetId = programs.addChronicTarget(patientId, ChronicTargetInput(ChronicConditionType.DIABETES, "Fasting glucose", "80", "130", "mg/dL", "Target"))
        assertFalse(programs.observeTargets(patientId).first().single().isApproved)
        fails<AccessDeniedException> { programs.approveChronicTarget(draftTargetId) }

        sessions.start(doctor)
        programs.approveChronicTarget(draftTargetId)
        fails<com.medinest.professional.core.model.ConflictException> { programs.approveChronicTarget(draftTargetId) }
        fails<ValidationException> {
            programs.logChronicMetric(urgentPatientId, ChronicMetricInput(ChronicMetricName.FASTING_GLUCOSE, "120", unit = "mg/dL", targetId = draftTargetId))
        }
        assertTrue(programs.observeTargets(patientId).first().single().isApproved)

        programs.logChronicMetric(patientId, ChronicMetricInput(ChronicMetricName.FASTING_GLUCOSE, "148", unit = "mg/dL", targetId = draftTargetId))
        assertEquals(1, programs.observeChronicMetrics(patientId).first().size)

        sessions.start(reception)
        fails<AccessDeniedException> { programs.observeTargets(patientId).first() }
    }

    @Test
    fun caregiversRequireExplicitConsentAndReferralsEnforceDoctorRole() = runTest {
        sessions.start(reception)
        fails<ValidationException> {
            programs.addCaregiverLink(patientId, CaregiverLinkInput(null, "Amina", FamilyRelationRole.SPOUSE, "555", consentGranted = false, canLogCare = true, canReceiveReminders = true, canViewClinicalSummary = false))
        }
        val linkId = programs.addCaregiverLink(patientId, CaregiverLinkInput(null, "Amina", FamilyRelationRole.SPOUSE, "555", consentGranted = true, canLogCare = true, canReceiveReminders = true, canViewClinicalSummary = false))
        assertTrue(programs.observeCaregivers(patientId).first().single().consentGranted)
        programs.revokeCaregiverLink(linkId)
        assertFalse(programs.observeCaregivers(patientId).first().single().active)

        fails<AccessDeniedException> {
            programs.createReferral(patientId, ReferralInput(specialty = "Cardiology", referredToName = "Dr Heart", priority = ReferralPriority.URGENT, reason = "Evaluation"))
        }
        sessions.start(doctor)
        val refId = programs.createReferral(patientId, ReferralInput(specialty = "Cardiology", referredToName = "Dr Heart", priority = ReferralPriority.URGENT, reason = "Evaluation"))
        programs.updateReferralStatus(refId, ReferralStatus.COMPLETED, "Echo scheduled")
        assertEquals(ReferralStatus.COMPLETED, programs.observeReferrals(patientId).first().single().status)
        fails<com.medinest.professional.core.model.ConflictException> { programs.updateReferralStatus(refId, ReferralStatus.SENT, "") }
    }

    @Test
    fun clinicQueueOrdersByAcuityAndRehabRequiresDoctorApproval() = runTest {
        sessions.start(reception)
        val routineVisit = programs.checkInPatient(patientId, TriageAcuity.NON_URGENT, "Refill check", "")
        val emergentVisit = programs.checkInPatient(urgentPatientId, TriageAcuity.EMERGENT, "Chest tightness", "SpO2 94%")

        sessions.start(doctor)
        val queue = programs.observeActiveQueue().first()
        assertEquals(2, queue.size)
        assertEquals(emergentVisit, queue[0].id)
        assertEquals(routineVisit, queue[1].id)

        programs.advanceVisitStage(emergentVisit, ClinicVisitStage.IN_CONSULTATION)
        fails<ValidationException> { programs.advanceVisitStage(emergentVisit, ClinicVisitStage.DISCHARGED) }
        programs.dischargeVisit(emergentVisit, "Stabilized and referred", "Return in 48h")
        fails<com.medinest.professional.core.model.ConflictException> { programs.advanceVisitStage(emergentVisit, ClinicVisitStage.TRIAGED) }
        assertEquals(1, programs.observeActiveQueue().first().size)

        // Preventive & Rehab workflow
        val prevId = programs.addPreventiveItem(patientId, PreventiveInput(PreventiveKind.SCREENING, "Annual lipid panel", "Fasting lipid profile", LocalDate.now().plusDays(14)))
        programs.completePreventiveItem(prevId)
        assertEquals(PreventiveStatus.COMPLETED, programs.observePreventive(patientId).first().single().status)

        sessions.start(nurse)
        val planId = programs.createRehabPlan(patientId, RehabPlanInput("Knee mobility", "Post-ACL repair", "90 deg flexion", "Daily"))
        fails<ValidationException> { programs.logRehabSession(patientId, RehabSessionInput(planId, mobilityScore = 5, painScore = 4)) }

        sessions.start(doctor)
        programs.approveRehabPlan(planId)
        programs.addRehabExercise(planId, RehabExerciseInput("Heel slides", "3", "12", "10"))
        val plan = programs.observeRehabPlans(patientId).first().single()
        assertEquals(RehabPlanStatus.ACTIVE, plan.status)
        assertEquals(1, plan.exercises.size)

        fails<ValidationException> { programs.logRehabSession(urgentPatientId, RehabSessionInput(planId, mobilityScore = 7, painScore = 2)) }
        programs.logRehabSession(patientId, RehabSessionInput(planId, mobilityScore = 7, painScore = 2, milestoneNote = "Full extension", completedExercises = "1"))
        assertEquals(1, programs.observeRehabSessions(patientId).first().size)
    }
}
