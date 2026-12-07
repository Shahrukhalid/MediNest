package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.FeedType
import com.medinest.professional.core.model.GrowthIndicator
import com.medinest.professional.core.model.GrowthInput
import com.medinest.professional.core.model.LengthMethod
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.VaccineStatus
import com.medinest.professional.core.model.WhoGrowth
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
class PediatricRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var patients: PatientRepository
    private lateinit var ped: PediatricRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var reception: Session
    private lateinit var babyId: String
    private val dob = LocalDate.now().minusDays(200)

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
        patients = PatientRepository(db.patientDao(), sessions, audit, tx, clock, ZoneOffset.UTC)
        val who = WhoGrowth.load { ctx.assets.open(it) }
        ped = PediatricRepository(db.pediatricDao(), db.patientDao(), who, sessions, audit, tx, clock)
        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        sessions.start(doctor)
        babyId = (patients.register(PatientDraft(fullName = "Baby Boy", dateOfBirth = dob, sex = Sex.MALE), false) as RegistrationResult.Created).patient.id
    }

    @After fun tearDown() = db.close()

    @Test fun growthIsAssessedAgainstBundledWhoTables() = runTest {
        sessions.start(nurse)
        ped.addGrowth(babyId, GrowthInput(LocalDate.now(), weightKg = "7.0", lengthCm = "66", lengthMethod = LengthMethod.RECUMBENT, headCm = "43"))
        val g = ped.observeGrowth(babyId).first().single()
        assertEquals(200L, g.ageDays)
        // Same value as the JVM test: boys, day 200, 7.0 kg → z −1.3777 (WHO daily tables).
        assertEquals(-1.3777, g.assessments.getValue(GrowthIndicator.WEIGHT_FOR_AGE).zScore, 1e-3)
        assertEquals(4, g.assessments.size)
        assertTrue(g.assessments.containsKey(GrowthIndicator.BMI_FOR_AGE_0_5))
        // Premature patient (<37w) gets corrected age below 24 months
        sessions.start(doctor)
        val premieId = (patients.register(PatientDraft(fullName = "Premie", dateOfBirth = dob, sex = Sex.FEMALE, gestationalAgeWeeks = 32), false) as RegistrationResult.Created).patient.id
        sessions.start(nurse)
        ped.addGrowth(premieId, GrowthInput(LocalDate.now(), weightKg = "5.8", lengthCm = "61", lengthMethod = LengthMethod.RECUMBENT))
        val pg = ped.observeGrowth(premieId).first().single()
        val wfa = pg.assessments.getValue(GrowthIndicator.WEIGHT_FOR_AGE)
        assertTrue("Expected prematurity correction note", wfa.note?.contains("32 wk gestation") == true)
        fails<ValidationException> { ped.addGrowth(babyId, GrowthInput(LocalDate.now(), weightKg = "700")) }
        fails<ValidationException> { ped.addGrowth(babyId, GrowthInput(dob.minusDays(1), weightKg = "3")) }
    }

    @Test fun logsValidationAndRoles() = runTest {
        sessions.start(nurse)
        val now = Instant.now()
        ped.addFeeding(babyId, now, FeedType.FORMULA, null, "", "120", "")
        fails<ValidationException> { ped.addFeeding(babyId, now, FeedType.FORMULA, null, "", "", "") }
        fails<ValidationException> { ped.addSleep(babyId, now, now.minusSeconds(60), com.medinest.professional.core.model.SleepKind.NAP, "") }
        fails<ValidationException> { ped.addVaccination(babyId, "BCG", "", VaccineStatus.GIVEN, null, null, "", "", "") }
        ped.addVaccination(babyId, "BCG", "Birth dose", VaccineStatus.GIVEN, dob, null, "A12", "Left arm", "")
        assertEquals(1, ped.observeFeeding(babyId).first().size)
        val f = ped.observeFeeding(babyId).first().single()
        ped.markInError(babyId, "feeding", f.id)
        assertEquals(0, ped.observeFeeding(babyId).first().size)

        sessions.start(reception)
        fails<AccessDeniedException> { ped.observeGrowth(babyId).first() }
        fails<AccessDeniedException> { ped.addFeeding(babyId, now, FeedType.FORMULA, null, "", "100", "") }
    }
}
