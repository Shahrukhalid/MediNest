package com.medinest.professional.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiModel
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.AiSettings
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.AnalysisStatus
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ContextCategory
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.ProxyConfig
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.Usage
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.core.network.AiTransport
import com.medinest.professional.core.security.PasswordHasher
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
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
class AiRepositoryTest {
    private lateinit var db: MediNestDatabase
    private lateinit var sessions: SessionManager
    private lateinit var ai: AiRepository
    private lateinit var hub: com.medinest.professional.core.ai.AiOrchestrator
    private lateinit var doctor: Session
    private lateinit var nurse: Session
    private lateinit var patientId: String
    private val sent = mutableListOf<Pair<String, List<ChatTurn>>>()
    private var unavailable = setOf<String>()
    private val settings = MutableStateFlow(AiSettings(enabled = true, baseUrl = "https://proxy.example", model = "primary/model", fallbackModels = listOf("backup/model"), hasToken = true))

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
        val ped = PediatricRepository(db.pediatricDao(), db.patientDao(), WhoGrowth.load { ctx.assets.open(it) }, sessions, audit, tx, clock)
        val transport = object : AiTransport {
            override suspend fun config(baseUrl: String, token: String) = ProxyConfig("", emptyList())
            override suspend fun models(baseUrl: String, token: String) = listOf(AiModel("primary/model", "P", null, true))
            override fun chat(baseUrl: String, token: String, model: String, messages: List<ChatTurn>): Flow<AiEvent> = flow {
                sent += model to messages
                if (model in unavailable) throw AiError.ModelUnavailable(model)
                emit(AiEvent.Delta("Summary: "))
                emit(AiEvent.Delta("no concerns recorded."))
                emit(AiEvent.Done(model, Usage(100, 8)))
            }
        }
        val source = object : AiSettingsSource {
            override val settings = this@AiRepositoryTest.settings
            override suspend fun current() = this@AiRepositoryTest.settings.value
            override suspend fun token() = "client-token"
        }
        val gateway = com.medinest.professional.core.ai.ClinicGatewayProvider(transport, source)
        val active = object : com.medinest.professional.core.ai.ActiveProviderSource {
            override val activeId = kotlinx.coroutines.flow.flowOf(com.medinest.professional.core.model.AiProviders.CLINIC_GATEWAY)
            override suspend fun setActive(id: String) = Unit
        }
        hub = com.medinest.professional.core.ai.AiOrchestrator(setOf(gateway), active)
        ai = AiRepository(db.aiDao(), db.patientDao(), db.clinicalDao(), db.medicationDao(), db.analyticsDao(), db.documentDao(), db.staffDao(), ped, hub, sessions, audit, tx, clock)
        doctor = auth.completeInitialSetup(Clinic("", "Clinic", null, null, null, null, "UTC", null), NewStaff("Dr Owner", "own", "pass1234", StaffRole.DOCTOR, true))
        fun s(m: StaffMember) = Session(m.id, doctor.clinicId, m.fullName, m.username, m.role, false)
        nurse = s(staff.createStaff(NewStaff("Nurse", "nur", "pass1234", StaffRole.NURSE, false)))
        sessions.start(doctor)
        patientId = (patients.register(PatientDraft(fullName = "Zainab Unique-Name", dateOfBirth = LocalDate.of(2019, 5, 5), phone = "0300 9876543"), false) as RegistrationResult.Created).patient.id
        patients.addAllergy(patientId, "Penicillin", "Rash", AllergySeverity.SEVERE)
    }

    @After fun tearDown() = db.close()

    @Test fun consentIsRequiredAndIdentifiersAreNeverSent() = runTest {
        sessions.start(doctor)
        val conv = ai.startConversation(patientId, "Summary")
        val cats = setOf(ContextCategory.DEMOGRAPHICS, ContextCategory.ALLERGIES)
        fails<AiError.ConsentRequired> { ai.send(conv, "Summarize", cats).toList() }
        assertTrue(sent.isEmpty())
        ai.recordConsent(patientId, true, "Mother agreed")
        val events = ai.send(conv, "Summarize", cats).toList()
        assertTrue(events.last() is AiEvent.Done)
        val payload = sent.single().second.joinToString("\n") { it.content }
        assertTrue(payload.contains("Penicillin"))
        assertFalse(payload.contains("Zainab")); assertFalse(payload.contains("Unique-Name")); assertFalse(payload.contains("9876543")); assertFalse(payload.contains("MN-"))
        val msgs = ai.observeMessages(conv).first()
        assertEquals(listOf(AiRole.USER, AiRole.ASSISTANT), msgs.map { it.role })
        assertEquals(100, msgs.last().usage!!.promptTokens)
        assertTrue(msgs.last().sources.any { it.kind == "Allergy" })
    }

    @Test fun consentIsScopedToTheProvider() = runTest {
        sessions.start(doctor)
        // A consent recorded for some other provider must not authorize sending to the clinic gateway.
        db.aiDao().insertConsent(com.medinest.professional.core.database.entity.ConsentRecordEntity(
            java.util.UUID.randomUUID().toString(), patientId, "AI_SHARING", true, null, System.currentTimeMillis(), doctor.staffId, "openrouter"))
        val conv = ai.startConversation(patientId, "x")
        fails<AiError.ConsentRequired> { ai.send(conv, "Summarize", setOf(ContextCategory.ALLERGIES)).toList() }
        // Records made before provider choice existed (no scope) still cover the clinic gateway they were given for.
        db.aiDao().insertConsent(com.medinest.professional.core.database.entity.ConsentRecordEntity(
            java.util.UUID.randomUUID().toString(), patientId, "AI_SHARING", true, null, System.currentTimeMillis() + 1, doctor.staffId, null))
        assertTrue(ai.send(conv, "Summarize", setOf(ContextCategory.ALLERGIES)).toList().last() is AiEvent.Done)
        assertTrue(ai.recipientDescription().contains("proxy.example"))
    }

    @Test fun messagesRecordTheProviderAndTheHubNeverSwitchesProvider() = runTest {
        sessions.start(doctor)
        val conv = ai.startConversation(null, "Term")
        ai.send(conv, "Explain tachycardia", emptySet()).toList()
        val rows = db.aiDao().messages(conv)
        assertTrue(rows.all { it.provider == com.medinest.professional.core.model.AiProviders.CLINIC_GATEWAY })
        assertEquals(listOf(com.medinest.professional.core.model.AiProviders.CLINIC_GATEWAY), hub.all().map { it.id })
        try { hub.select("unknown-provider"); fail() } catch (e: IllegalArgumentException) { }
        val check = hub.activeProvider().validateCredentials()
        assertTrue(check.ok)
        assertTrue(hub.activeProvider().capabilities("primary/model")!!.streaming == true)
        assertEquals(null, hub.activeProvider().capabilities("primary/model")!!.images)
    }

    @Test fun fallsBackWhenModelUnavailableAndRespectsDisable() = runTest {
        sessions.start(doctor)
        unavailable = setOf("primary/model")
        val conv = ai.startConversation(null, "Term")
        ai.send(conv, "Explain tachycardia", emptySet()).toList()
        assertEquals(listOf("primary/model", "backup/model"), sent.map { it.first })
        assertEquals("backup/model", ai.observeMessages(conv).first().last().model)
        settings.value = settings.value.copy(enabled = false)
        fails<AiError.Disabled> { ai.send(conv, "again", emptySet()).toList() }
    }

    private suspend fun labReport(status: String, day: LocalDate, hb: Double): String {
        val id = java.util.UUID.randomUUID().toString()
        db.documentDao().insertReport(
            com.medinest.professional.core.database.entity.LabReportEntity(id, patientId, null, day.toEpochDay(), "City Lab", "LAB_CBC", status, null, null, System.currentTimeMillis(), doctor.staffId),
        )
        db.documentDao().insertResult(
            com.medinest.professional.core.database.entity.LabResultEntity(java.util.UUID.randomUUID().toString(), id, 0, "Haemoglobin", "haemoglobin", hb.toString(), hb, "g/dL",
                12.0, 15.5, "", "", "OCR", 1, "Haemoglobin $hb g/dL"),
        )
        return id
    }

    @Test fun labExplanationUsesVerifiedValuesAndBecomesAnApprovableDraft() = runTest {
        sessions.start(doctor)
        ai.recordConsent(patientId, true, "")
        labReport("VERIFIED", LocalDate.of(2025, 9, 1), 12.6)
        val draftReport = labReport("DRAFT", LocalDate.of(2026, 3, 1), 11.0)
        fails<com.medinest.professional.core.model.ValidationException> { ai.explainLabReport(draftReport).toList() }
        val current = labReport("VERIFIED", LocalDate.of(2026, 3, 1), 11.2)
        ai.explainLabReport(current).toList()
        val payload = sent.last().second.joinToString("\n") { it.content }
        assertTrue(payload.contains("Haemoglobin: 11.2 g/dL; laboratory interval 12–15.5; compared with interval: below"))
        assertTrue(payload.contains("previous 12.6 on 2025-09-01, change -1.4"))
        assertFalse(payload.contains("Zainab")); assertFalse(payload.contains("City Lab")); assertFalse(payload.contains("9876543"))
        val a = ai.observeLabAnalyses(current).first().single()
        assertEquals(AnalysisStatus.DRAFT, a.status)
        assertEquals(current, a.labReportId)
        assertTrue(a.sources.any { it.kind == "Calculated change" })
        ai.review(a.id, true)
        assertEquals(AnalysisStatus.APPROVED, ai.observeAnalyses(patientId).first().single { it.labReportId == current }.status)
    }

    @Test fun periodSummaryOnlySendsRecordsInsideTheRange() = runTest {
        sessions.start(doctor)
        ai.recordConsent(patientId, true, "")
        labReport("VERIFIED", LocalDate.of(2025, 1, 10), 12.6)
        labReport("VERIFIED", LocalDate.of(2026, 3, 1), 11.2)
        val ctx = ai.buildContext(patientId, setOf(ContextCategory.LABS, ContextCategory.ALLERGIES), com.medinest.professional.core.model.DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)))
        assertTrue(ctx.text.contains("Period: 2026-01-01 to 2026-12-31"))
        assertTrue(ctx.text.contains("2026-03-01 Haemoglobin: 11.2"))
        assertFalse(ctx.text.contains("2025-01-10"))
        assertTrue("current allergies are not limited by period", ctx.text.contains("Penicillin"))
    }

    private class FakeCopilotSettings(var value: CopilotSettings) : CopilotSettingsSource {
        override val settings get() = kotlinx.coroutines.flow.flowOf(value)
        override suspend fun save(value: CopilotSettings) { this.value = value }
    }

    private fun copilot(settings: FakeCopilotSettings): CopilotRepository {
        val clock = Clock.systemUTC()
        val scheduler = object : CopilotScheduler { override fun kick() = Unit; override fun scheduleDaily(hour: Int) = Unit; override fun cancelDaily() = Unit }
        return CopilotRepository(settings, scheduler, ai, db.aiDao(), sessions, AuditLogger(db.auditLogDao(), clock), clock)
    }

    @Test fun copilotReadsEveryNewReportOnceAndRemovesIdentifiers() = runTest {
        sessions.start(doctor)
        val settings = FakeCopilotSettings(CopilotSettings())
        val cp = copilot(settings)
        cp.save(autoAnalyze = true, dailyReport = true, hour = 8)
        assertEquals(doctor.staffId, settings.value.actorId)
        val lab = labReport("VERIFIED", LocalDate.now(), 11.2)
        db.documentDao().updateReport(db.documentDao().getReport(lab)!!.copy(verifiedAt = System.currentTimeMillis(), verifiedBy = doctor.staffId))
        val docId = java.util.UUID.randomUUID().toString()
        db.documentDao().insert(com.medinest.professional.core.database.entity.MedicalDocumentEntity(
            docId, patientId, "Ultrasound", "ULTRASOUND", "application/pdf", "u.pdf", 10, "x", "u.mne", null, 1, "DONE", null, false, System.currentTimeMillis(), doctor.staffId,
        ))
        db.documentDao().upsertText(com.medinest.professional.core.database.entity.DocumentTextEntity(docId, 1,
            "Patient: Zainab Unique-Name MN-000001 Tel 0300 9876543\nLiver normal size. Hb 11.2 g/dL (12.0 - 15.5)", "ocr", System.currentTimeMillis()))
        sessions.lock()

        assertEquals("without consent nothing is sent", 0, cp.sweep())
        assertTrue(sent.isEmpty())
        sessions.start(doctor); ai.recordConsent(patientId, true, ""); sessions.lock()

        assertEquals(2, cp.sweep())
        val docPayload = sent.last().second.joinToString("\n") { it.content }
        assertTrue(docPayload.contains("Liver normal size"))
        assertTrue("lab values kept", docPayload.contains("(12.0 - 15.5)"))
        assertFalse(docPayload.contains("Zainab")); assertFalse(docPayload.contains("Unique-Name")); assertFalse(docPayload.contains("9876543")); assertFalse(docPayload.contains("MN-000001"))
        assertEquals("already analyzed items are not repeated", 0, cp.sweep())
        val drafts = ai.observeAnalyses(patientId).first()
        assertTrue(drafts.any { it.labReportId == lab && it.status == AnalysisStatus.DRAFT })
        assertTrue(drafts.any { it.documentId == docId && it.status == AnalysisStatus.DRAFT })

        val digest = cp.daily()
        assertEquals(1, digest.activePatients)
        assertEquals(1, digest.patientReports)
        assertTrue(digest.draftsPending >= 3)
        assertFalse(DailyDigestText.details(digest).contains("Zainab"))
    }

    @Test fun draftsNeedClinicianApprovalAndNursesCannotUseAi() = runTest {
        sessions.start(doctor)
        ai.recordConsent(patientId, true, "")
        val conv = ai.startConversation(patientId, "Visit")
        ai.send(conv, "Draft visit summary", emptySet()).toList()
        val answer = ai.observeMessages(conv).first().last()
        ai.saveAsDraft(answer.id, "visit_summary")
        val draft = ai.observeAnalyses(patientId).first().single()
        assertEquals(AnalysisStatus.DRAFT, draft.status)
        assertEquals(1, ai.observePendingDrafts().first())
        sessions.start(nurse)
        fails<AccessDeniedException> { ai.startConversation(null, "x") }
        fails<AccessDeniedException> { ai.review(draft.id, true) }
        sessions.start(doctor)
        ai.review(draft.id, true)
        assertEquals(AnalysisStatus.APPROVED, ai.observeAnalyses(patientId).first().single().status)
    }
}
