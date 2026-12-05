package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AppointmentDraft
import com.medinest.professional.core.model.AppointmentStatus
import com.medinest.professional.core.model.AppointmentType
import com.medinest.professional.core.model.BookingResult
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class AppointmentRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var appts: AppointmentRepository
    private val scheduled = mutableMapOf<String, Instant>()
    private lateinit var reception: Session
    private lateinit var drA: Session
    private lateinit var drB: Session
    private lateinit var patientA: String
    private lateinit var patientB: String
    private val day = LocalDate.now(ZoneOffset.UTC).plusDays(3)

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
        val fake = object : ReminderScheduler {
            override fun schedule(appointmentId: String, fireAt: Instant) { scheduled[appointmentId] = fireAt }
            override fun cancel(appointmentId: String) { scheduled.remove(appointmentId) }
        }
        appts = AppointmentRepository(db.appointmentDao(), db.patientDao(), db.clinicDao(), fake, sessions, audit, tx, clock)
        val admin = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Admin", "adm", "pass1234", StaffRole.ADMINISTRATOR, true))
        fun s(m: StaffMember) = Session(m.id, admin.clinicId, m.fullName, m.username, m.role, false)
        drA = s(staff.createStaff(NewStaff("Dr A", "dra", "pass1234", StaffRole.DOCTOR, false)))
        drB = s(staff.createStaff(NewStaff("Dr B", "drb", "pass1234", StaffRole.DOCTOR, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        sessions.start(admin)
        patientA = (patients.register(PatientDraft(fullName = "Pat A", dateOfBirth = LocalDate.of(1990, 1, 1), responsibleStaffId = drA.staffId), false) as RegistrationResult.Created).patient.id
        patientB = (patients.register(PatientDraft(fullName = "Pat B", dateOfBirth = LocalDate.of(1991, 1, 1), responsibleStaffId = drB.staffId), false) as RegistrationResult.Created).patient.id
    }

    @After fun tearDown() = db.close()

    private fun draft(patient: String, time: String, doctor: String?) =
        AppointmentDraft(AppointmentType.APPOINTMENT, "", patient, doctor, day, time, 20, 60, "")

    @Test fun bookingConflictsAndReminders() = runTest {
        sessions.start(reception)
        val first = (appts.save(null, draft(patientA, "10:00", drA.staffId), false) as BookingResult.Saved).id
        assertEquals(day.atTime(9, 0).toInstant(ZoneOffset.UTC), scheduled[first])
        val clash = appts.save(null, draft(patientB, "10:10", drA.staffId), false)
        assertTrue(clash is BookingResult.Conflicts)
        assertEquals(1, appts.observeRange(day.atStartOfDay().toInstant(ZoneOffset.UTC), day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)).first().size)
        assertTrue(appts.save(null, draft(patientB, "10:10", drA.staffId), true) is BookingResult.Saved)

        fails<ValidationException> { appts.setStatus(first, AppointmentStatus.CANCELLED, " ") }
        appts.setStatus(first, AppointmentStatus.CANCELLED, "Patient called")
        assertTrue(first !in scheduled)
        assertEquals(AppointmentStatus.CANCELLED, appts.observe(first).first()!!.status)
    }

    @Test fun reschedulingMovesTheReminder() = runTest {
        sessions.start(reception)
        val id = (appts.save(null, draft(patientA, "10:00", null), false) as BookingResult.Saved).id
        appts.save(id, draft(patientA, "15:30", null).copy(reminderMinutes = 15), false)
        assertEquals(day.atTime(15, 15).toInstant(ZoneOffset.UTC), scheduled[id])
        val a = appts.observe(id).first()!!
        assertEquals(Duration.ofMinutes(20), Duration.between(a.start, a.end))
    }

    @Test fun doctorsSeeOnlyTheirPatientsAppointments() = runTest {
        sessions.start(reception)
        appts.save(null, draft(patientA, "09:00", null), false)
        appts.save(null, draft(patientB, "11:00", null), false)
        val from = day.atStartOfDay().toInstant(ZoneOffset.UTC)
        val to = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)
        assertEquals(2, appts.observeRange(from, to).first().size)
        sessions.start(drA)
        assertEquals(listOf("Pat A"), appts.observeRange(from, to).first().map { it.patientName })
        fails<ValidationException> { appts.save(null, AppointmentDraft(type = AppointmentType.APPOINTMENT, patientId = null, date = day), false) }
    }
}
