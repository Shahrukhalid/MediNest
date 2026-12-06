package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.DrugConcept
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.ReferenceError
import com.medinest.professional.core.model.ReferenceParsers
import com.medinest.professional.core.model.ReferenceSource
import com.medinest.professional.core.model.RegionSettings
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.network.DrugLabelService
import com.medinest.professional.core.network.DrugTerminologyService
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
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
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

@RunWith(AndroidJUnit4::class)
class ReferenceAndInteropTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var refs: ReferenceRepository
    private lateinit var interop: InteropRepository
    private lateinit var admin: Session
    private lateinit var reception: Session
    private lateinit var patientId: String
    private val region = object : RegionSettingsSource {
        val state = MutableStateFlow(RegionSettings())
        override val settings = state
        override suspend fun save(value: RegionSettings) { state.value = value }
    }
    private var offline = false
    private val queries = mutableListOf<String>()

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
        val terminology = object : DrugTerminologyService {
            override val source = ReferenceSource.RXNORM
            override suspend fun searchRaw(name: String): String {
                queries += name
                if (offline) throw ReferenceError.Network("offline")
                return """{"drugGroup":{"conceptGroup":[{"conceptProperties":[{"rxcui":"308182","name":"amoxicillin 250 MG Oral Capsule","tty":"SCD"}]}]}}"""
            }
            override fun parse(raw: String) = ReferenceParsers.rxnormDrugs(raw)
        }
        val labels = object : DrugLabelService {
            override val source = ReferenceSource.OPENFDA
            override suspend fun labelRaw(rxcui: String): String? = null
            override fun parse(raw: String) = ReferenceParsers.openFdaLabel(raw)
        }
        refs = ReferenceRepository(region, terminology, labels, db.referenceCacheDao(), sessions, audit, clock)
        interop = InteropRepository(db.patientDao(), db.clinicalDao(), db.medicationDao(), db.documentDao(), db.aiDao(), db.clinicDao(), sessions, audit, clock)
        admin = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr Admin", "adm", "pass1234", StaffRole.DOCTOR, true))
        val r = staff.createStaff(NewStaff("Front Desk", "rec", "pass1234", StaffRole.RECEPTIONIST, false))
        reception = Session(r.id, admin.clinicId, r.fullName, r.username, r.role, false)
        sessions.start(admin)
        patientId = (patients.register(PatientDraft(fullName = "Export Person", dateOfBirth = LocalDate.of(1990, 4, 4)), false) as RegistrationResult.Created).patient.id
        patients.addAllergy(patientId, "Penicillin", "Rash", AllergySeverity.SEVERE)
    }

    @After fun tearDown() = db.close()

    @Test fun referencesAreOffByDefaultCachedAndServedOffline() = runTest {
        sessions.start(admin)
        fails<ReferenceError.Disabled> { refs.searchDrugs("amoxicillin") }
        fails<ValidationException> { refs.saveSettings("Pakistan", true) }
        refs.saveSettings("pk", true)
        assertEquals(RegionSettings("PK", true), region.state.value)
        fails<ValidationException> { refs.searchDrugs("a") }

        val first = refs.searchDrugs("Amoxicillin")
        assertEquals(listOf(DrugConcept("308182", "amoxicillin 250 MG Oral Capsule", "SCD")), first.value)
        assertFalse(first.fromCache)
        val second = refs.searchDrugs("amoxicillin ")
        assertTrue("second lookup comes from the saved copy", second.fromCache)
        assertEquals(1, queries.size)

        assertNull(refs.label("308182").value)
        fails<ValidationException> { refs.label("12; DROP") }

        offline = true
        fails<ReferenceError.Network> { refs.searchDrugs("ibuprofen") }

        sessions.start(reception)
        fails<AccessDeniedException> { refs.searchDrugs("amoxicillin") }
        fails<AccessDeniedException> { refs.saveSettings("US", false) }
    }

    @Test fun fhirExportNeedsClinicalAccessAndIsAudited() = runTest {
        sessions.start(admin)
        val bundle = JSONObject(interop.exportFhirBundle(patientId))
        assertEquals("Bundle", bundle.getString("resourceType"))
        val types = (0 until bundle.getJSONArray("entry").length()).map { bundle.getJSONArray("entry").getJSONObject(it).getJSONObject("resource").getString("resourceType") }
        assertEquals(listOf("Patient", "AllergyIntolerance"), types)
        assertTrue(db.auditLogDao().observeForEntity("patient", patientId).first().any { it.action == "FHIR_EXPORTED" })
        sessions.start(reception)
        fails<AccessDeniedException> { interop.exportFhirBundle(patientId) }
    }
}
