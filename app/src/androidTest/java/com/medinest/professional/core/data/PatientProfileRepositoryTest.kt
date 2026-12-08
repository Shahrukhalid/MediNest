package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AdvanceDirective
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DirectiveInput
import com.medinest.professional.core.model.IdentifiersInput
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.SmokingStatus
import com.medinest.professional.core.model.SocialHistoryInput
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.SurgicalInput
import com.medinest.professional.core.model.TagInput
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext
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

@RunWith(AndroidJUnit4::class)
class PatientProfileRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var profile: PatientProfileRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var reception: Session
    private lateinit var patientId: String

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
        profile = PatientProfileRepository(db.patientProfileDao(), db.patientDao(), sessions, audit, tx, clock)

        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Profile Patient", dateOfBirth = LocalDate.of(1985, 3, 4), sex = Sex.FEMALE), false) as RegistrationResult.Created).patient.id
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun identifiersAreDemographicAndDirectivesAreDoctorOnly() = runTest {
        sessions.start(reception)
        fails<ValidationException> { profile.saveIdentifiers(patientId, IdentifiersInput(nationalId = "12")) }
        profile.saveIdentifiers(patientId, IdentifiersInput(nationalId = "35202-1234567-1", passportNumber = "ab12345", preferredLanguage = "Urdu", organDonor = true))
        val info = profile.observeEmergency(patientId).first()!!
        assertEquals("AB12345", info.passportNumber)
        assertEquals(AdvanceDirective.NOT_RECORDED, info.advanceDirective)
        fails<AccessDeniedException> { profile.saveDirectives(patientId, DirectiveInput(AdvanceDirective.DNR)) }

        sessions.start(doctor)
        profile.saveDirectives(patientId, DirectiveInput(AdvanceDirective.DNR, "Signed 2026", "Difficult airway"))
        val after = profile.observeEmergency(patientId).first()!!
        assertEquals(AdvanceDirective.DNR, after.advanceDirective)
        assertEquals("35202-1234567-1", after.nationalId) // directives keep identifiers
        assertEquals("Difficult airway", after.criticalAlert)
    }

    @Test
    fun tagsRejectDuplicatesAndAlertFlagsNeedClinicalStaff() = runTest {
        sessions.start(reception)
        val vip = profile.addTag(patientId, TagInput("VIP"))
        fails<ValidationException> { profile.addTag(patientId, TagInput("vip")) }
        fails<AccessDeniedException> { profile.addTag(patientId, TagInput("Fall risk", isAlert = true)) }

        sessions.start(nurse)
        val fall = profile.addTag(patientId, TagInput("Fall risk", isAlert = true))
        assertEquals(listOf("Fall risk", "VIP"), profile.observeTags(patientId).first().map { it.label })

        sessions.start(reception)
        fails<AccessDeniedException> { profile.removeTag(fall) }
        profile.removeTag(vip)
        assertEquals(1, profile.observeTags(patientId).first().size)
    }

    @Test
    fun surgicalAndSocialHistoryValidateAndRespectRoles() = runTest {
        sessions.start(reception)
        fails<AccessDeniedException> { profile.observeSurgical(patientId).first() }

        sessions.start(nurse)
        fails<ValidationException> { profile.addSurgical(patientId, SurgicalInput("Appendectomy", LocalDate.now().plusDays(1))) }
        fails<ValidationException> { profile.addSurgical(patientId, SurgicalInput("Appendectomy", LocalDate.of(1980, 1, 1))) }
        val id = profile.addSurgical(patientId, SurgicalInput("Appendectomy", LocalDate.of(2010, 6, 1), "City Hospital"))
        assertEquals(1, profile.observeSurgical(patientId).first().size)
        fails<AccessDeniedException> { profile.markSurgicalEnteredInError(id) }

        sessions.start(doctor)
        profile.markSurgicalEnteredInError(id)
        assertTrue(profile.observeSurgical(patientId).first().isEmpty())

        fails<ValidationException> { profile.saveSocial(patientId, SocialHistoryInput(smoking = SmokingStatus.NEVER, packYears = "5")) }
        assertNull(profile.observeSocial(patientId).first())
        profile.saveSocial(patientId, SocialHistoryInput(smoking = SmokingStatus.FORMER, packYears = "12.5", occupation = "Teacher"))
        assertEquals(12.5, profile.observeSocial(patientId).first()!!.packYears!!, 0.0)
    }
}
