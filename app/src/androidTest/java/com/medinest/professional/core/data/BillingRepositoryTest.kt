package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.InsuranceInput
import com.medinest.professional.core.model.InvoiceInput
import com.medinest.professional.core.model.InvoiceLineInput
import com.medinest.professional.core.model.InvoiceStatus
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PaymentMethod
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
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
class BillingRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var billing: BillingRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var reception: Session
    private lateinit var patientId: String
    private lateinit var otherPatientId: String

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
        billing = BillingRepository(db.billingDao(), db.patientDao(), db.clinicalDao(), sessions, audit, tx, clock)

        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr", "doc", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Billing Patient", dateOfBirth = LocalDate.of(1970, 2, 2), sex = Sex.MALE), false) as RegistrationResult.Created).patient.id
        otherPatientId = (patients.register(PatientDraft(fullName = "Other Patient", dateOfBirth = LocalDate.of(1971, 3, 3), sex = Sex.FEMALE), false) as RegistrationResult.Created).patient.id
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun invoiceTotalsPaymentsAndNumbering() = runTest {
        sessions.start(reception)
        val first = billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("Consultation", "1", "1500"), InvoiceLineInput("Dressing", "2", "250.50")), discount = "1", currency = "PKR"))
        val second = billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("Follow-up", "1", "500")), currency = "PKR"))
        val list = billing.observeInvoices(patientId).first()
        val inv = list.single { it.id == first }
        assertEquals(200100L, inv.subtotalMinor)
        assertEquals(200000L, inv.totalMinor)
        assertEquals(2, inv.lines.size)
        assertEquals(inv.number + 1, list.single { it.id == second }.number)

        fails<ValidationException> { billing.recordPayment(first, "2000.01", PaymentMethod.CASH, "") }
        billing.recordPayment(first, "500", PaymentMethod.CARD, "R-1")
        assertEquals(InvoiceStatus.PARTIAL, billing.observeInvoices(patientId).first().single { it.id == first }.status)
        billing.recordPayment(first, "1500", PaymentMethod.CASH, "")
        val paid = billing.observeInvoices(patientId).first().single { it.id == first }
        assertEquals(InvoiceStatus.PAID, paid.status)
        assertEquals(0L, paid.balanceMinor)
        assertEquals(2, paid.payments.size)
    }

    @Test
    fun validationAndRoles() = runTest {
        sessions.start(reception)
        fails<ValidationException> { billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("", "1", "")))) }
        fails<ValidationException> { billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("X", "1", "100")), discount = "101", currency = "PKR")) }
        fails<ValidationException> { billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("X", "1", "100")), currency = "XYZ")) }
        val otherCoverage = billing.addInsurance(otherPatientId, InsuranceInput(payerName = "State Life", memberId = "M-1"))
        fails<ValidationException> { billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("X", "1", "100")), currency = "PKR", insuranceId = otherCoverage)) }
        fails<ValidationException> { billing.addInsurance(patientId, InsuranceInput(payerName = "A", memberId = "1", validFrom = LocalDate.of(2026, 1, 2), validTo = LocalDate.of(2026, 1, 1))) }

        val a = billing.addInsurance(patientId, InsuranceInput(payerName = "Jubilee", memberId = "J-1", isPrimary = true))
        billing.addInsurance(patientId, InsuranceInput(payerName = "Adamjee", memberId = "A-1", isPrimary = true))
        val cov = billing.observeInsurance(patientId).first()
        assertEquals(1, cov.count { it.isPrimary })
        assertEquals("Adamjee", cov.first().payerName)
        assertTrue(cov.any { it.id == a })

        val inv = billing.createInvoice(patientId, InvoiceInput(listOf(InvoiceLineInput("X", "1", "100")), currency = "PKR"))
        fails<AccessDeniedException> { billing.voidInvoice(inv, "Duplicate") }

        sessions.start(nurse)
        fails<AccessDeniedException> { billing.addInsurance(patientId, InsuranceInput(payerName = "X", memberId = "1")) }

        sessions.start(doctor)
        fails<ValidationException> { billing.voidInvoice(inv, " ") }
        billing.voidInvoice(inv, "Duplicate")
        fails<com.medinest.professional.core.model.ConflictException> { billing.recordPayment(inv, "10", PaymentMethod.CASH, "") }
        assertEquals(0L, billing.observeInvoices(patientId).first().single { it.id == inv }.balanceMinor)
    }
}
