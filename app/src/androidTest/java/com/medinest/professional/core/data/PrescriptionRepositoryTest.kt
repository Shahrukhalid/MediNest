package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.MedicationSource
import com.medinest.professional.core.model.MedicationStatus
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PrescriptionItemInput
import com.medinest.professional.core.model.PrescriptionStatus
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.WarningKind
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

@RunWith(AndroidJUnit4::class)
class PrescriptionRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var rx: PrescriptionRepository
    private lateinit var patients: PatientRepository
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var patientId: String

    private suspend inline fun <reified T : Throwable> fails(block: () -> Unit) {
        try { block(); fail("expected ${T::class.simpleName}") } catch (e: Throwable) { assertTrue("got $e", e is T) }
    }

    private fun amox() = PrescriptionItemInput(
        medicineName = "Amoxil", activeIngredient = "Amoxicillin", strength = "250 mg/5 ml", dosage = "5 ml", route = "Oral",
        frequency = "Three times daily", duration = "5 days", quantity = "1 bottle",
    )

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
        rx = PrescriptionRepository(db.medicationDao(), db.patientDao(), db.clinicDao(), sessions, audit, tx, clock)
        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr Owner", "owner", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Child Patient", dateOfBirth = LocalDate.of(2021, 1, 1)), false) as RegistrationResult.Created).patient.id
        patients.addAllergy(patientId, "Penicillin", "Hives", AllergySeverity.SEVERE)
    }

    @After fun tearDown() = db.close()

    @Test fun allergyWarningBlocksIssueUntilAcknowledged() = runTest {
        sessions.start(doctor)
        val id = rx.createDraft(patientId, null)
        val warnings = rx.addItem(id, amox())
        assertEquals(WarningKind.ALLERGY_CLASS, warnings.single().kind)
        fails<ValidationException> { rx.issue(id) }
        val item = rx.observeItems(id).first().single()
        rx.acknowledgeWarnings(item.id, "Allergy history disputed; tolerated amoxicillin in 2024 per records")
        rx.issue(id)
        assertEquals(PrescriptionStatus.ISSUED, rx.observePrescription(id).first()!!.status)
        val meds = rx.observePatientMedications(patientId).first()
        assertEquals(MedicationStatus.ACTIVE, meds.single().status)
        assertEquals(MedicationSource.PRESCRIBED_HERE, meds.single().source)
        fails<ConflictException> { rx.addItem(id, amox().copy(medicineName = "Other", activeIngredient = "Zinc")) }
        assertEquals("Child Patient", rx.printData(id).patient.fullName)
    }

    @Test fun cancellingIssuedPrescriptionNeedsReasonAndStopsItsMedicines() = runTest {
        sessions.start(doctor)
        val id = rx.createDraft(patientId, null)
        rx.addItem(id, amox().copy(medicineName = "Calpol", activeIngredient = "Paracetamol"))
        rx.issue(id)
        fails<ValidationException> { rx.cancel(id, " ") }
        rx.cancel(id, "Wrong strength")
        assertEquals(PrescriptionStatus.CANCELLED, rx.observePrescription(id).first()!!.status)
        assertEquals(MedicationStatus.STOPPED, rx.observePatientMedications(patientId).first().single().status)
    }

    @Test fun nursesRecordReportedMedicinesButCannotPrescribe() = runTest {
        sessions.start(nurse)
        fails<AccessDeniedException> { rx.createDraft(patientId, null) }
        rx.addExternalMedication(patientId, PrescriptionItemInput(medicineName = "Vitamin D drops"), MedicationSource.PATIENT_REPORTED, "From pharmacy")
        val m = rx.observePatientMedications(patientId).first().single()
        fails<AccessDeniedException> { rx.stopMedication(m.id, "x") }

        sessions.start(doctor)
        val id = rx.createDraft(patientId, null)
        val w = rx.addItem(id, amox().copy(medicineName = "D-drops", activeIngredient = "Vitamin D drops"))
        assertTrue(w.any { it.kind == WarningKind.DUPLICATE_THERAPY })
        rx.reconcile(patientId, mapOf(m.id to "Not taking any more"))
        assertEquals(MedicationStatus.STOPPED, rx.observePatientMedications(patientId).first().single().status)
    }

    @Test fun catalogSearch() = runTest {
        sessions.start(doctor)
        rx.addCatalogMedicine("Panadol", "Paracetamol", "500 mg", "Tablet", "Oral")
        assertEquals("Panadol", rx.searchCatalog("parac").single().name)
        assertTrue(rx.searchCatalog("x").isEmpty())
    }
}
