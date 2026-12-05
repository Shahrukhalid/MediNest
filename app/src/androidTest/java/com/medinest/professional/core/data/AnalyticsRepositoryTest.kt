package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.files.OcrEngine
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.GrowthInput
import com.medinest.professional.core.model.Granularity
import com.medinest.professional.core.model.LabResult
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalType
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.core.security.KeystoreDataKeyProvider
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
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
class AnalyticsRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var analytics: AnalyticsRepository
    private lateinit var clinical: ClinicalRepository
    private lateinit var docs: DocumentRepository
    private lateinit var ped: PediatricRepository
    private lateinit var drA: Session
    private lateinit var reception: Session
    private lateinit var admin: Session
    private lateinit var pA: String
    private lateinit var pB: String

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
        ped = PediatricRepository(db.pediatricDao(), db.patientDao(), WhoGrowth.load { ctx.assets.open(it) }, sessions, audit, tx, clock)
        val store = DocumentStore(ctx, KeystoreDataKeyProvider(ctx))
        docs = DocumentRepository(
            db.documentDao(), db.patientDao(), store, object : DocumentProcessingScheduler { override fun schedule(documentId: String) = Unit },
            sessions, audit, tx, clock,
        )
        analytics = AnalyticsRepository(db.analyticsDao(), db.patientDao(), db.clinicDao(), sessions, audit, clock)
        admin = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Owner", "own", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, admin.clinicId, m.fullName, m.username, m.role, false)
        drA = s(staff.createStaff(NewStaff("Dr A", "dra", "pass1234", StaffRole.DOCTOR, false)))
        reception = s(staff.createStaff(NewStaff("Rec", "rec", "pass1234", StaffRole.RECEPTIONIST, false)))
        sessions.start(admin)
        pA = (patients.register(PatientDraft(fullName = "Child A", dateOfBirth = LocalDate.now().minusYears(3), responsibleStaffId = drA.staffId), false) as RegistrationResult.Created).patient.id
        pB = (patients.register(PatientDraft(fullName = "Adult B", dateOfBirth = LocalDate.of(1970, 1, 1)), false) as RegistrationResult.Created).patient.id
    }

    @After fun tearDown() = db.close()

    @Test fun weightTrendMergesVitalsAndGrowthAndComputesStats() = runTest {
        sessions.start(admin)
        clinical.recordVitals(pA, listOf(VitalInput(VitalType.WEIGHT, "14.0")), Instant.now().minusSeconds(86_400 * 10), null)
        ped.addGrowth(pA, GrowthInput(LocalDate.now(), weightKg = "14.6"))
        clinical.recordVitals(pA, listOf(VitalInput(VitalType.BLOOD_PRESSURE, "100", "60")), Instant.now(), null)
        val w = analytics.trend(pA, TrendMetric.WEIGHT, null, Granularity.RAW, null, null)
        assertEquals(listOf(14.0, 14.6), w.series.single().points.map { it.value })
        val bp = analytics.trend(pA, TrendMetric.BLOOD_PRESSURE, null, Granularity.RAW, null, null)
        assertEquals(listOf("Systolic", "Diastolic"), bp.series.map { it.name })
        assertEquals(60.0, bp.series[1].points.single().value, 0.0)
        val recent = analytics.trend(pA, TrendMetric.WEIGHT, null, Granularity.RAW, Instant.now().minusSeconds(86_400 * 2), null)
        assertEquals(1, recent.series.single().points.size)
    }

    @Test fun labTrendKeepsOneUnitAndUsesPrintedReference() = runTest {
        sessions.start(admin)
        fun hb(v: String, unit: String) = LabResult(testName = "Haemoglobin", valueText = v, unit = unit, refLow = 11.0, refHigh = 14.0)
        listOf(Triple(LocalDate.now().minusDays(60), "10.5", "g/dL"), Triple(LocalDate.now().minusDays(30), "105", "g/L"), Triple(LocalDate.now(), "11.8", "g/dL"))
            .forEach { (d, v, u) ->
                val id = docs.createLabReport(pA, null, d, null, DocumentCategory.LAB_CBC)
                docs.saveResults(id, listOf(hb(v, u)), verify = true)
            }
        assertEquals(listOf("Haemoglobin"), analytics.labTests(pA))
        val t = analytics.trend(pA, TrendMetric.LAB, "Haemoglobin", Granularity.RAW, null, null)
        assertEquals(listOf(10.5, 11.8), t.series.single().points.map { it.value })
        assertTrue(t.series.single().source.contains("1 in other units"))
        assertEquals(11.0, t.band!!.low!!, 0.0)
    }

    @Test fun clinicAnalyticsAreScopedAndRoleLimited() = runTest {
        sessions.start(admin)
        listOf(pA, pB).forEach { p ->
            val e = clinical.startEncounter(p)
            clinical.addDiagnosis(e, "Acute otitis media", null, DiagnosisCertainty.CONFIRMED, true, null)
            clinical.finalize(e, EncounterContent(chiefComplaint = "Ear pain"))
        }
        val all = analytics.clinic()
        assertEquals(2, all.consultations.sumOf { it.count })
        assertEquals(listOf("Acute otitis media" to 2), all.topDiagnoses)

        sessions.start(drA)
        val own = analytics.clinic()
        assertTrue(own.scopedToOwnPatients)
        assertEquals(1, own.consultations.sumOf { it.count })
        assertEquals(1, own.sexCounts.values.sum())

        sessions.start(reception)
        val rec = analytics.clinic()
        assertTrue(!rec.includesClinical && rec.topDiagnoses.isEmpty() && rec.consultations.isEmpty())
        try { analytics.trend(pA, TrendMetric.WEIGHT, null, Granularity.RAW, null, null); fail() } catch (e: AccessDeniedException) { }
    }
}
