package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ActivityCategory
import com.medinest.professional.core.model.ActivityIntensity
import com.medinest.professional.core.model.CarePlanCategory
import com.medinest.professional.core.model.CarePlanStatus
import com.medinest.professional.core.model.CarePlanTaskStatus
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.ConsentType
import com.medinest.professional.core.model.DietaryCategory
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.FeedType
import com.medinest.professional.core.model.FluidType
import com.medinest.professional.core.model.MaternalPhase
import com.medinest.professional.core.model.MealRelation
import com.medinest.professional.core.model.MealType
import com.medinest.professional.core.model.MedForm
import com.medinest.professional.core.model.MedicationScheduleType
import com.medinest.professional.core.model.MedicationSource
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PrescriptionItemInput
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.SleepKind
import com.medinest.professional.core.model.SleepQuality
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.SymptomStatus
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class CareExpansionRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var ped: PediatricRepository
    private lateinit var rx: PrescriptionRepository
    private lateinit var activity: ActivityRepository
    private lateinit var care: CareExpansionRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var reception: Session
    private lateinit var assistant: Session
    private lateinit var patientId: String
    private val clock = Clock.systemUTC()

    private suspend inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("expected ${T::class.simpleName}") } catch (e: Throwable) { assertTrue("got $e", e is T) }
    }

    @Before fun setUp() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, MediNestDatabase::class.java).build()
        sessions = SessionManager(clock, 600_000)
        val tx = RoomTransactionRunner(db)
        val audit = AuditLogger(db.auditLogDao(), clock)
        val hasher = PasswordHasher(1_000)
        val auth = AuthRepository(db.clinicDao(), db.staffDao(), hasher, sessions, audit, tx, clock, EmptyCoroutineContext)
        val staff = StaffRepository(db.staffDao(), hasher, sessions, audit, tx, clock, EmptyCoroutineContext)
        val patients = PatientRepository(db.patientDao(), sessions, audit, tx, clock, ZoneOffset.UTC)
        val who = WhoGrowth.load { ctx.assets.open(it) }

        ped = PediatricRepository(db.pediatricDao(), db.patientDao(), who, sessions, audit, tx, clock, db.careExpansionDao())
        rx = PrescriptionRepository(db.medicationDao(), db.patientDao(), db.clinicDao(), sessions, audit, tx, clock)
        activity = ActivityRepository(ctx, db.activityDao(), db.patientDao(), db.medicationDao(), sessions, audit, clock)
        care = CareExpansionRepository(db.careExpansionDao(), db.patientDao(), db.activityDao(), db.auditLogDao(), sessions, audit, tx, clock)

        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr Jane", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse Amy", "nur", "pass1234", StaffRole.NURSE, false)))
        reception = s(staff.createStaff(NewStaff("Rec Bob", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        assistant = s(staff.createStaff(NewStaff("MA Kim", "makim", "pass1234", StaffRole.MEDICAL_ASSISTANT, false)))

        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Elena Stone", dateOfBirth = LocalDate.now().minusYears(28), sex = Sex.FEMALE), false) as RegistrationResult.Created).patient.id
    }

    @After fun tearDown() = db.close()

    @Test fun babyCareSolidsAndSleepTimerFlow() = runTest {
        sessions.start(nurse)
        val now = Instant.now()
        ped.addFeeding(patientId, now, FeedType.SOLIDS, null, "15", "80", "Ate well", foodItem = "Pureed peas", quantityUnit = "g", source = EntrySource.CAREGIVER)
        val feed = ped.observeFeeding(patientId).first().single()
        assertEquals("Pureed peas", feed.foodItem)
        assertEquals("g", feed.quantityUnit)
        assertEquals(EntrySource.CAREGIVER, feed.source)

        ped.startSleepTimer(patientId, SleepKind.NAP, EntrySource.CAREGIVER, "Quiet room")
        assertEquals(SleepKind.NAP, ped.observeActiveSleepTimer(patientId).first()?.kind)
        ped.stopSleepTimer(patientId, wakeCount = 1, quality = SleepQuality.RESTFUL)
        assertNull(ped.observeActiveSleepTimer(patientId).first())
        val sleep = ped.observeSleep(patientId).first().single()
        assertEquals(1, sleep.wakeCount)
        assertEquals(SleepQuality.RESTFUL, sleep.quality)
    }

    @Test fun medicationSnoozeTakenRefillAndAdherence() = runTest {
        sessions.start(nurse)
        rx.addExternalMedication(
            patientId,
            PrescriptionItemInput(medicineName = "Iron", activeIngredient = "Ferrous sulfate", dosage = "1 Pill", route = "Oral", frequency = "Once daily"),
            MedicationSource.EXTERNAL,
            null,
        )
        val med = rx.observePatientMedications(patientId).first().single()
        rx.configureRefillAlert(med.id, remainingDoses = 6, threshold = 5, enabled = true)

        activity.saveReminderSchedule(
            patientId = patientId,
            medicationId = med.id,
            times = listOf(LocalTime.of(0, 5)),
            scheduleType = MedicationScheduleType.DAILY,
            mealRelation = MealRelation.BEFORE_MEALS,
            medForm = MedForm.PILL,
            doseLabel = "1 Pill",
            snoozeMinutes = 15,
        )

        val slot = activity.today(patientId).first().single()
        assertEquals(MealRelation.BEFORE_MEALS, slot.mealRelation)
        assertEquals(MedForm.PILL, slot.medForm)

        // Snooze, then take: remaining doses should drop from 6 -> 5 and trigger refill alert!
        activity.recordDoseOutcome(slot, patientId, DoseOutcome.SNOOZED, EntrySource.CAREGIVER)
        val snoozedSlot = activity.today(patientId).first().single()
        assertEquals(DoseOutcome.SNOOZED, snoozedSlot.parsedOutcome)

        activity.recordDoseOutcome(snoozedSlot, patientId, DoseOutcome.TAKEN, EntrySource.CAREGIVER)
        val updatedMed = rx.observePatientMedications(patientId).first().single()
        assertEquals(5, updatedMed.remainingDoses)
        assertTrue(updatedMed.needsRefill)

        rx.logRefill(med.id, 30)
        val refilled = rx.observePatientMedications(patientId).first().single()
        assertEquals(35, refilled.remainingDoses)
        assertFalse(refilled.needsRefill)

        val adh = activity.adherence(patientId, 1).first()
        assertEquals(1, adh.taken)
        assertEquals(100.0, adh.adherencePercent!!, 0.01)
    }

    @Test fun careModulesConsentGatesAndClinicianApproval() = runTest {
        sessions.start(nurse)
        val now = Instant.now()
        care.addNutrition(patientId, now, MealType.LUNCH, "Grilled chicken", "150g", "420", "", EntrySource.CAREGIVER)
        care.addDietaryRestriction(patientId, "Peanut allergy", DietaryCategory.ALLERGY_AVOIDANCE, "", EntrySource.CLINICIAN)
        care.addHydration(patientId, now, FluidType.WATER, "300", "", EntrySource.CAREGIVER)
        care.addSymptom(patientId, now, "Headache", 6, "45", SymptomStatus.ONGOING, "", EntrySource.PATIENT_REPORTED)
        care.addPhysicalActivity(patientId, now, ActivityCategory.REHABILITATION, "Walking", "20", ActivityIntensity.LIGHT, "None", false, "", EntrySource.CAREGIVER)

        assertEquals(1, care.observeNutrition(patientId).first().size)
        assertEquals(1, care.observeDietaryRestrictions(patientId).first().size)
        assertEquals(1, care.observeHydration(patientId).first().size)
        assertEquals(1, care.observeSymptoms(patientId).first().size)
        assertEquals(1, care.observePhysicalActivity(patientId).first().size)

        // Maternal & Mental wellness require explicit consent
        fails<AccessDeniedException> {
            care.addMaternalHealth(patientId, LocalDate.now(), MaternalPhase.PREGNANCY, "24", "2", "", "", "140", "Normal", "", "", "", "", "", EntrySource.CLINICIAN)
        }
        fails<AccessDeniedException> {
            care.addMentalWellness(patientId, now, 4, 2, 4, "Work", "Walk", "Private note", true, EntrySource.PATIENT_REPORTED)
        }

        care.setConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING, true)
        care.setConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING, true)
        care.addMaternalHealth(patientId, LocalDate.now(), MaternalPhase.PREGNANCY, "24", "2", "", "", "140", "Normal", "", "", "", "", "", EntrySource.CLINICIAN)
        care.addMentalWellness(patientId, now, 4, 2, 4, "Work", "Walk", "Secret journal text", true, EntrySource.PATIENT_REPORTED)

        assertEquals(1, care.observeMaternalHealth(patientId).first().size)
        assertEquals(1, care.observeMentalWellness(patientId).first().size)

        // Unified timeline masks private mental wellness note
        val timeline = care.observeUnifiedTimeline(patientId, includeAudit = false).first()
        val wellnessItem = timeline.first { it.kindLabel == "Mental wellness" }
        assertFalse(wellnessItem.detail.orEmpty().contains("Secret journal text"))

        // A medical assistant (vitals only) sees private wellness scores but never the private text
        sessions.start(assistant)
        val maView = care.observeMentalWellness(patientId).first().single()
        assertEquals(null, maView.journalNote)
        assertEquals(null, maView.triggers)
        sessions.start(nurse)
        assertEquals("Secret journal text", care.observeMentalWellness(patientId).first().single().journalNote)

        // Care Plan requires Doctor approval
        val planId = care.createCarePlan(
            patientId, "Post-op Recovery", CarePlanCategory.POST_OP_REHAB,
            "Restore mobility", "Walk twice daily", LocalDate.now(), null, null,
            initialTasks = listOf("Morning walk" to "Daily"),
            approveImmediately = false,
        )
        val draftPlan = care.observeCarePlans(patientId).first().single()
        assertEquals(CarePlanStatus.DRAFT, draftPlan.status)

        // Nurse cannot approve or complete task on draft plan
        fails<AccessDeniedException> { care.approveCarePlan(planId) }
        fails<ConflictException> { care.setCarePlanTaskStatus(draftPlan.tasks.single().id, CarePlanTaskStatus.COMPLETED) }

        // Doctor approves, then task can be completed
        sessions.start(doctor)
        care.approveCarePlan(planId, "Approved")
        val approvedPlan = care.observeCarePlans(patientId).first().single()
        assertEquals(CarePlanStatus.APPROVED, approvedPlan.status)

        sessions.start(nurse)
        care.setCarePlanTaskStatus(approvedPlan.tasks.single().id, CarePlanTaskStatus.COMPLETED)
        assertEquals(CarePlanTaskStatus.COMPLETED, care.observeCarePlans(patientId).first().single().tasks.single().status)

        // Receptionist is denied care access
        sessions.start(reception)
        fails<AccessDeniedException> { care.observeNutrition(patientId).first() }
        fails<AccessDeniedException> { care.observeCarePlans(patientId).first() }
    }
}
