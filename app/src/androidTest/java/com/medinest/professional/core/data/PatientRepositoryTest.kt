package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AgeGroup
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.DuplicateReason
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PatientFilter
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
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
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/** Exercises the real Room schema and SQL (directory query, access rules, duplicates) on a device. */
@RunWith(AndroidJUnit4::class)
class PatientRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var patients: PatientRepository
    private lateinit var admin: Session
    private lateinit var drA: Session
    private lateinit var drB: Session
    private lateinit var reception: Session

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

        admin = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Admin", "admin", "pass1234", StaffRole.ADMINISTRATOR, true))
        fun s(m: com.medinest.professional.core.model.StaffMember) = Session(m.id, admin.clinicId, m.fullName, m.username, m.role, false)
        drA = s(staff.createStaff(NewStaff("Dr A", "dra", "pass1234", StaffRole.DOCTOR, false)))
        drB = s(staff.createStaff(NewStaff("Dr B", "drb", "pass1234", StaffRole.DOCTOR, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
    }

    @After fun tearDown() = db.close()

    private fun draft(name: String, dob: LocalDate = LocalDate.of(2020, 5, 1), phone: String = "", doctor: String? = null) =
        PatientDraft(fullName = name, dateOfBirth = dob, phone = phone, responsibleStaffId = doctor)

    private suspend fun register(d: PatientDraft) = (patients.register(d, false) as RegistrationResult.Created).patient

    @Test fun numbersAreSequentialAndSearchWorks() = runTest {
        sessions.start(reception)
        val a = register(draft("Ayesha Khan", phone = "0300 1234567", doctor = drA.staffId))
        val b = register(draft("Omar Farooq", dob = LocalDate.of(1980, 1, 1), doctor = drB.staffId))
        assertEquals(a.number + 1, b.number)
        assertEquals(listOf(a.id), patients.observeDirectory(PatientFilter(query = "ayesha")).first().map { it.patient.id })
        assertEquals(listOf(b.id), patients.observeDirectory(PatientFilter(query = b.displayId)).first().map { it.patient.id })
        assertEquals(listOf(a.id), patients.observeDirectory(PatientFilter(query = "1234567")).first().map { it.patient.id })
        assertEquals(listOf(a.id), patients.observeDirectory(PatientFilter(ageGroup = AgeGroup.CHILD)).first().map { it.patient.id })
        assertEquals(listOf(b.id), patients.observeDirectory(PatientFilter(ageGroup = AgeGroup.ADULT)).first().map { it.patient.id })
    }

    @Test fun duplicatesAreFlaggedAndNeverSavedWithoutConfirmation() = runTest {
        sessions.start(reception)
        register(draft("Ayesha Khan", doctor = drA.staffId))
        val r = patients.register(draft("Aysha Khan"), false)
        assertTrue(r is RegistrationResult.PossibleDuplicates)
        assertEquals(DuplicateReason.SIMILAR_NAME_AND_DOB, (r as RegistrationResult.PossibleDuplicates).candidates.single().reasons.first())
        assertEquals(1, patients.observeDirectory(PatientFilter()).first().size)
        assertTrue(patients.register(draft("Aysha Khan"), true) is RegistrationResult.Created)
        assertEquals(2, patients.observeDirectory(PatientFilter()).first().size)
    }

    @Test fun doctorsSeeOnlyTheirPatients() = runTest {
        sessions.start(reception)
        val a = register(draft("Patient A", doctor = drA.staffId))
        val b = register(draft("Patient B", dob = LocalDate.of(1990, 2, 2), doctor = drB.staffId))
        sessions.start(drA)
        assertEquals(listOf(a.id), patients.observeDirectory(PatientFilter()).first().map { it.patient.id })
        try { patients.observePatient(b.id).first(); fail("doctor opened another doctor's patient") } catch (e: AccessDeniedException) {}
        sessions.start(admin)
        patients.grantDoctorAccess(b.id, drA.staffId)
        sessions.start(drA)
        assertEquals(2, patients.observeDirectory(PatientFilter()).first().size)
    }

    @Test fun receptionistCannotReadOrWriteAllergies() = runTest {
        sessions.start(drA)
        val p = register(draft("Child One"))
        patients.addAllergy(p.id, "Penicillin", "Rash", AllergySeverity.SEVERE)
        assertEquals(1, patients.observeAllergies(p.id).first().size)
        sessions.start(reception)
        try { patients.observeAllergies(p.id).first(); fail() } catch (e: AccessDeniedException) {}
        try { patients.addAllergy(p.id, "Latex", null, AllergySeverity.MILD); fail() } catch (e: AccessDeniedException) {}
        assertEquals(1, patients.observeDirectory(PatientFilter()).first().single().activeAllergyCount)
    }

    @Test fun changesAreAuditedOnThePatientTimeline() = runTest {
        sessions.start(drA)
        val p = register(draft("Timeline Kid"))
        patients.recordView(p.id)
        patients.update(p.id, draft("Timeline Kid", phone = "0300 7654321", doctor = drA.staffId))
        val actions = patients.observeTimeline(p.id).first().map { it.action }
        assertTrue(actions.containsAll(listOf("CREATE", "VIEW", "UPDATE")))
    }
}
