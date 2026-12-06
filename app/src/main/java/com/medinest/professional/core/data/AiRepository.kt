package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.AiDao
import com.medinest.professional.core.database.dao.AnalyticsDao
import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.AiAnalysisEntity
import com.medinest.professional.core.database.entity.AiConversationEntity
import com.medinest.professional.core.database.entity.AiMessageEntity
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AiAnalysis
import com.medinest.professional.core.model.AiConversation
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiMessage
import com.medinest.professional.core.model.AiModel
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.AnalysisStatus
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.ConsentType
import com.medinest.professional.core.model.ContextCategory
import com.medinest.professional.core.model.ContextSource
import com.medinest.professional.core.model.AnalysisKind
import com.medinest.professional.core.model.DateRange
import com.medinest.professional.core.model.LabExplainPrompt
import com.medinest.professional.core.model.LabMath
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.LabResult
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.ResultSource
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.GrowthIndicator
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.model.PatientContext
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PromptBuilder
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.Usage
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.formatPatientNumber
import com.medinest.professional.core.model.Redactor
import com.medinest.professional.core.model.DocumentSummaryPrompt
import com.medinest.professional.core.model.QuickAction
import com.medinest.professional.core.network.AiTransport
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Facts selected for AI context. The type has no fields for name, patient number, contact details or address,
 * so identifiers cannot be included by construction.
 */
data class PatientFacts(
    val age: String?,
    val sex: Sex?,
    val allergies: List<String>,
    val conditions: List<String>,
    val medicines: List<String>,
    val vitals: List<String>,
    val labs: List<String>,
    val consultations: List<String>,
    val growth: List<String>,
)

object ContextRenderer {
    fun render(f: PatientFacts, categories: Set<ContextCategory>, sources: List<ContextSource>, period: DateRange? = null): PatientContext {
        val parts = buildList {
            if (period != null) add("Period: ${period.from} to ${period.to}. Allergies, conditions and current medicines are the current list, not limited to this period.")
            if (ContextCategory.DEMOGRAPHICS in categories) add("Age: ${f.age ?: "not recorded"}; sex: ${f.sex?.name?.lowercase() ?: "not recorded"}")
            fun section(c: ContextCategory, title: String, items: List<String>) {
                if (c in categories) add("$title:\n" + (items.takeIf { it.isNotEmpty() }?.joinToString("\n") { "- $it" } ?: "- none recorded (absence is not confirmation)"))
            }
            section(ContextCategory.ALLERGIES, "Allergies", f.allergies)
            section(ContextCategory.CONDITIONS, "Medical conditions", f.conditions)
            section(ContextCategory.MEDICATIONS, "Current medicines", f.medicines)
            section(ContextCategory.VITALS, "Recent vital signs", f.vitals)
            section(ContextCategory.LABS, "Verified laboratory results (with the laboratory's reference interval)", f.labs)
            section(ContextCategory.CONSULTATIONS, "Recent finalized consultations", f.consultations)
            section(ContextCategory.GROWTH, "Growth (WHO Child Growth Standards z-scores)", f.growth)
        }
        return PatientContext(parts.joinToString("\n\n"), sources, categories)
    }
}

internal object SourceCodec {
    fun encode(s: List<ContextSource>): String? = s.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.kind}\t${it.description.replace('\t', ' ').replace('\n', ' ')}\t${it.date.orEmpty()}" }
    fun decode(s: String?): List<ContextSource> = s.orEmpty().lines().mapNotNull { l -> l.split('\t').takeIf { it.size == 3 }?.let { ContextSource(it[0], it[1], it[2].ifEmpty { null }) } }
}

/**
 * AI assistant. Rules enforced here, not only in the UI:
 * - AI must be enabled by an administrator and the user needs USE_AI.
 * - Patient data is sent only with recorded AI-sharing consent, only for patients the user may access,
 *   only for categories the clinician selected, and never with identifiers.
 * - Answers are stored as AI messages; saving into the record creates a DRAFT that a clinician must approve.
 */
@Singleton
class AiRepository @Inject constructor(
    private val dao: AiDao,
    private val patients: PatientDao,
    private val clinical: ClinicalDao,
    private val meds: MedicationDao,
    private val analytics: AnalyticsDao,
    private val documents: DocumentDao,
    private val staff: com.medinest.professional.core.database.dao.StaffDao,
    private val pediatric: PediatricRepository,
    private val transport: AiTransport,
    private val settings: AiSettingsSource,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private fun requireUser(): Session = sessions.require(Permission.USE_AI)

    /**
     * The provider that receives patient data. Only the clinic gateway exists so far; consent is recorded per provider
     * so adding providers (BYOK, offline) can never reuse a consent given for a different recipient.
     */
    private val provider: String get() = com.medinest.professional.core.model.AiProviders.CLINIC_GATEWAY

    /** Who receives the data, in words for the consent dialog: provider name plus the gateway's host. */
    suspend fun recipientDescription(): String {
        val host = runCatching { java.net.URI(settings.current().baseUrl).host }.getOrNull()
        return "Clinic AI gateway" + (host?.let { " ($it)" } ?: "")
    }

    private suspend fun requirePatient(s: Session, patientId: String): PatientEntity {
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p) || !s.has(Permission.VIEW_CLINICAL_NOTES)) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
        return p
    }

    private suspend fun connection(): Pair<String, String> {
        val st = settings.current()
        if (!st.enabled) throw AiError.Disabled()
        val token = settings.token()
        if (st.baseUrl.isBlank() || token.isNullOrBlank()) throw AiError.NotConfigured()
        return st.baseUrl to token
    }

    // ---------- Models ----------

    suspend fun models(): List<AiModel> {
        sessions.require(Permission.CONFIGURE_AI)
        val st = settings.current()
        val token = settings.token() ?: throw AiError.NotConfigured()
        if (st.baseUrl.isBlank()) throw AiError.NotConfigured()
        return transport.models(st.baseUrl, token)
    }

    suspend fun modelChain(): List<String> {
        val st = settings.current()
        val (url, token) = connection()
        val proxy = runCatching { transport.config(url, token) }.getOrNull()
        return (listOf(st.model.ifBlank { proxy?.defaultModel.orEmpty() }) + st.fallbackModels + proxy?.fallbackModels.orEmpty())
            .filter { it.isNotBlank() }.distinct().ifEmpty { throw AiError.NotConfigured() }
    }

    // ---------- Consent ----------

    fun observeConsent(patientId: String): Flow<Boolean?> =
        dao.observeLatestConsent(patientId, ConsentType.AI_SHARING.name, provider).map { it?.granted }

    suspend fun recordConsent(patientId: String, granted: Boolean, notes: String) {
        val s = requireUser()
        requirePatient(s, patientId)
        tx.run {
            dao.insertConsent(ConsentRecordEntity(UUID.randomUUID().toString(), patientId, ConsentType.AI_SHARING.name, granted, Validators.optionalText(notes, 300), clock.millis(), s.staffId, provider))
            audit.log(s.staffId, if (granted) "AI_CONSENT_GRANTED" else "AI_CONSENT_WITHDRAWN", "patient", patientId)
        }
    }

    // ---------- Context ----------

    /** Builds the exact text that would be sent, plus its sources, for the clinician to preview. */
    suspend fun buildContext(patientId: String, categories: Set<ContextCategory>, range: DateRange? = null): PatientContext {
        val s = requireUser()
        return contextFor(requirePatient(s, patientId), categories, range)
    }

    /** Callers must have checked access to [p] already. */
    private suspend fun contextFor(p: PatientEntity, categories: Set<ContextCategory>, range: DateRange?): PatientContext {
        val sources = mutableListOf<ContextSource>()
        val today = LocalDate.now(clock)
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
        fun inRange(d: LocalDate) = range == null || d in range
        fun inRange(ms: Long) = inRange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())
        val perSeries = if (range == null) 5 else 10

        val allergies = if (ContextCategory.ALLERGIES in categories) patients.observeActiveAllergies(p.id).first().map {
            sources += ContextSource("Allergy", it.substance, day(it.recordedAt)); "${it.substance} (${it.severity.lowercase()}${it.reaction?.let { r -> ", $r" } ?: ""})"
        } else emptyList()
        val conditions = if (ContextCategory.CONDITIONS in categories) patients.observeConditions(p.id).first().map {
            sources += ContextSource("Condition", it.name, day(it.recordedAt)); "${it.name} (${it.status.lowercase()})"
        } else emptyList()
        val medicines = if (ContextCategory.MEDICATIONS in categories) meds.activeMedications(p.id).map {
            sources += ContextSource("Medicine", it.medicineName, it.startedOn?.let { d -> LocalDate.ofEpochDay(d).toString() })
            listOfNotNull("${it.medicineName} (${it.activeIngredient})", it.strength, it.dosage, it.route, it.frequency).joinToString(", ")
        } else emptyList()
        val vitals = if (ContextCategory.VITALS in categories) listOf(
            "BLOOD_PRESSURE" to "mmHg", "HEART_RATE" to "bpm", "TEMPERATURE" to "°C", "OXYGEN_SATURATION" to "%", "RESPIRATORY_RATE" to "/min", "WEIGHT" to "kg", "HEIGHT" to "cm",
        ).flatMap { (type, unit) ->
            analytics.vitals(p.id, type).filter { inRange(it.t) }.takeLast(perSeries).map { v ->
                sources += ContextSource("Vital sign", type.lowercase().replace('_', ' '), day(v.t))
                "${day(v.t)} ${type.lowercase().replace('_', ' ')}: ${num(v.v)}${v.v2?.let { "/${num(it)}" } ?: ""} $unit"
            }
        } else emptyList()
        val labs = if (ContextCategory.LABS in categories) analytics.labTestNames(p.id).take(15).flatMap { test ->
            analytics.labSeries(p.id, NameMatching.normalize(test)).filter { inRange(LocalDate.ofEpochDay(it.day)) }.takeLast(if (range == null) 3 else 6).map { r ->
                val d = LocalDate.ofEpochDay(r.day).toString()
                sources += ContextSource("Lab result", test, d)
                "$d $test: ${num(r.v)} ${r.unit}" + if (r.lo != null || r.hi != null) " (lab reference ${r.lo?.let(::num) ?: ""}–${r.hi?.let(::num) ?: ""})" else " (no reference interval printed)"
            }
        } else emptyList()
        val consultations = if (ContextCategory.CONSULTATIONS in categories) clinical.observeEncountersForPatient(p.id).first()
            .filter { it.e.status == EncounterStatus.FINALIZED.name && inRange(it.e.encounterAt) }.take(if (range == null) 3 else 10).map { row ->
                val e = row.e
                val dx = clinical.observeDiagnoses(e.id).first().filterNot { it.enteredInError }.joinToString { "${it.description} (${it.certainty.lowercase()})" }
                sources += ContextSource("Consultation", e.chiefComplaint, day(e.encounterAt))
                "${day(e.encounterAt)}: complaint: ${e.chiefComplaint}; assessment: ${e.assessment.ifBlank { "not recorded" }}; diagnoses: ${dx.ifBlank { "none recorded" }}"
            } else emptyList()
        val growth = if (ContextCategory.GROWTH in categories && PatientAge.isChild(dob, today)) runCatching { pediatric.observeGrowth(p.id).first() }.getOrDefault(emptyList()).filter { inRange(it.measuredOn) }.take(perSeries).map { g ->
            sources += ContextSource("Growth", "WHO assessment", g.measuredOn.toString())
            "${g.measuredOn}: " + g.assessments.entries.joinToString { (ind, a) ->
                val v = when (ind) { GrowthIndicator.WEIGHT_FOR_AGE -> "${g.weightKg} kg"; GrowthIndicator.LENGTH_HEIGHT_FOR_AGE -> "${g.lengthCm} cm"; else -> "${g.headCm} cm" }
                "${ind.label} $v z=${"%.2f".format(java.util.Locale.ROOT, a.zScore)}"
            }.ifBlank { "outside WHO 0–5 y coverage" }
        } else emptyList()

        val facts = PatientFacts(PatientAge.describe(dob, today), Sex.valueOf(p.sex), allergies, conditions, medicines, vitals, labs, consultations, growth)
        return ContextRenderer.render(facts, categories, sources, range)
    }

    private fun num(v: Double) = com.medinest.professional.core.designsystem.component.fmtNum(v)

    // ---------- Conversations ----------

    fun observeConversations(): Flow<List<AiConversation>> {
        val s = requireUser()
        return dao.observeConversations(s.staffId).map { l -> l.map { AiConversation(it.id, it.patientId, it.title, Instant.ofEpochMilli(it.createdAt)) } }
    }

    fun observeMessages(conversationId: String): Flow<List<AiMessage>> = dao.observeMessages(conversationId).map { l ->
        l.map { m ->
            AiMessage(m.id, AiRole.valueOf(m.role), m.content, m.model, m.promptTokens?.let { Usage(it, m.completionTokens ?: 0) },
                SourceCodec.decode(m.sources), Instant.ofEpochMilli(m.createdAt))
        }
    }

    fun observeUsage(): Flow<Pair<Long, Long>> {
        val s = requireUser()
        return combine(dao.observePromptTokens(s.staffId), dao.observeCompletionTokens(s.staffId)) { a, b -> a to b }
    }

    suspend fun startConversation(patientId: String?, title: String): String {
        val s = requireUser()
        patientId?.let { requirePatient(s, it) }
        val id = UUID.randomUUID().toString()
        dao.insertConversation(AiConversationEntity(id, patientId, s.staffId, title.take(80).ifBlank { "Conversation" }, clock.millis()))
        return id
    }

    /**
     * Sends a question. With a patient conversation, consent is checked and the selected context is attached.
     * Tries the configured model, then fallbacks, when a model is unavailable before any text arrived.
     */
    fun send(conversationId: String, question: String, categories: Set<ContextCategory>, range: DateRange? = null): Flow<AiEvent> = flow {
        val s = requireUser()
        val q = question.trim().takeIf { it.isNotEmpty() } ?: throw ValidationException("question", "Type a question")
        if (q.length > 4000) throw ValidationException("question", "Question is too long")
        val conv = dao.conversation(conversationId)?.takeIf { it.staffId == s.staffId } ?: throw ConflictException("Conversation not found")
        val (url, token) = connection()
        val context = conv.patientId?.let { pid ->
            requirePatient(s, pid)
            if (dao.latestConsent(pid, ConsentType.AI_SHARING.name, provider)?.granted != true) throw AiError.ConsentRequired()
            if (categories.isEmpty()) null else buildContext(pid, categories, range)
        }
        val history = dao.messages(conversationId).map { ChatTurn(AiRole.valueOf(it.role), it.content) }
        val sources = context?.sources.orEmpty()
        val chain = modelChain()
        dao.insertMessage(AiMessageEntity(UUID.randomUUID().toString(), conversationId, AiRole.USER.name, q, null, null, null, SourceCodec.encode(sources), clock.millis()))
        conv.patientId?.let { audit.log(s.staffId, "AI_REQUEST", "patient", it) }
        stream(url, token, chain, conversationId, PromptBuilder.messages(context, history, q), sources)
    }

    /**
     * Streams an answer, trying the configured model and then fallbacks when a model is unavailable before any text
     * arrived. The complete answer is stored as an AI message; returns its id (null if the model returned no text).
     */
    private suspend fun FlowCollector<AiEvent>.stream(url: String, token: String, chain: List<String>, conversationId: String, messages: List<ChatTurn>, sources: List<ContextSource>): String? {
        for ((i, model) in chain.withIndex()) {
            var started = false
            var savedId: String? = null
            val text = StringBuilder()
            try {
                transport.chat(url, token, model, messages).collect { ev ->
                    when (ev) {
                        is AiEvent.Delta -> { started = true; text.append(ev.text); emit(ev) }
                        is AiEvent.Done -> {
                            if (text.isNotEmpty()) {
                                savedId = UUID.randomUUID().toString()
                                dao.insertMessage(
                                    AiMessageEntity(savedId!!, conversationId, AiRole.ASSISTANT.name, text.toString(), ev.model,
                                        ev.usage?.promptTokens, ev.usage?.completionTokens, SourceCodec.encode(sources), clock.millis()),
                                )
                            }
                            emit(ev)
                        }
                    }
                }
                return savedId
            } catch (e: AiError.ModelUnavailable) {
                if (started || i == chain.lastIndex) throw e
            }
        }
        return null
    }

    // ---------- Lab report explanation (Part 14, steps 13–16) ----------

    /**
     * Asks AI to explain one VERIFIED lab report. Only verified values, the laboratory's interval and changes calculated
     * by [LabMath] are sent. The answer is stored as a DRAFT analysis linked to the report; a clinician approves it
     * before it becomes part of the patient's timeline.
     */
    fun explainLabReport(reportId: String): Flow<AiEvent> = flow { labExplanation(requireUser(), reportId, auto = false) }

    /** Lab explanation; in [auto] mode problems that need a person (consent, unverified) skip quietly instead of throwing. */
    private suspend fun FlowCollector<AiEvent>.labExplanation(s: Session, reportId: String, auto: Boolean): String? {
        val report = documents.getReport(reportId) ?: throw ConflictException("Report not found")
        val p = requirePatient(s, report.patientId)
        if (report.status != LabReportStatus.VERIFIED.name) {
            if (auto) return null
            throw ValidationException("report", "Verify the extracted values before asking AI to explain them")
        }
        val (url, token) = connection()
        if (dao.latestConsent(p.id, ConsentType.AI_SHARING.name, provider)?.granted != true) { if (auto) return null; throw AiError.ConsentRequired() }

        val reportDate = LocalDate.ofEpochDay(report.reportDate)
        val previous = documents.previousVerified(p.id, report.id, report.reportDate).groupBy { it.res.testNameNormalized }
            .mapValues { (_, l) -> l.first() }
        val rows = documents.results(report.id).map { e ->
            val r = LabResult(e.id, e.testName, e.valueText, e.valueNum, e.unit, e.refLow, e.refHigh, e.refText, e.labFlag, ResultSource.valueOf(e.source), e.sourcePage, null)
            val prev = previous[e.testNameNormalized]
            val prevModel = prev?.res?.let { LabResult(it.id, it.testName, it.valueText, it.valueNum, it.unit, it.refLow, it.refHigh) }
            LabExplainPrompt.Row(r, LabMath.refStatus(r), LabMath.change(r, prevModel, prev?.let { LocalDate.ofEpochDay(it.reportDate) }))
        }
        if (rows.isEmpty()) { if (auto) return null; throw ValidationException("report", "This report has no results") }
        val question = LabExplainPrompt.question(reportDate, PatientAge.describe(LocalDate.ofEpochDay(p.dateOfBirthEpochDay), LocalDate.now(clock)), Sex.valueOf(p.sex), rows)
        return analysis(s, p, url, token, question, LabExplainPrompt.sources(reportDate, rows), AnalysisKind.LAB_REPORT, "Lab report $reportDate", auto, labReportId = report.id)
    }

    /** Runs one AI request as its own conversation and stores the answer as a DRAFT analysis. Returns the analysis id. */
    private suspend fun FlowCollector<AiEvent>.analysis(
        s: Session, p: PatientEntity, url: String, token: String, question: String, sources: List<ContextSource>,
        kind: String, title: String, auto: Boolean, labReportId: String? = null, documentId: String? = null,
    ): String? {
        val chain = modelChain()
        val convId = UUID.randomUUID().toString()
        dao.insertConversation(AiConversationEntity(convId, p.id, s.staffId, title, clock.millis()))
        dao.insertMessage(AiMessageEntity(UUID.randomUUID().toString(), convId, AiRole.USER.name, question, null, null, null, SourceCodec.encode(sources), clock.millis()))
        audit.log(s.staffId, if (auto) "AI_AUTO_REQUEST" else "AI_LAB_EXPLAIN_REQUEST", "patient", p.id)
        val messageId = stream(url, token, chain, convId, PromptBuilder.messages(null, emptyList(), question), sources) ?: return null
        val answer = dao.message(messageId) ?: return null
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertAnalysis(
                AiAnalysisEntity(id, p.id, messageId, kind, answer.content, AnalysisStatus.DRAFT.name, clock.millis(), s.staffId, null, null,
                    labReportId, SourceCodec.encode(sources), documentId),
            )
            audit.log(s.staffId, "AI_DRAFT_SAVED", "patient", p.id)
        }
        return id
    }

    // ---------- Copilot: background analysis on behalf of the administrator who enabled it ----------

    private val silent = FlowCollector<AiEvent> { }

    /** Session for the staff member who enabled the copilot, if they are still active and may use AI. */
    suspend fun copilotActor(staffId: String?): Session? {
        val u = staffId?.let { staff.findById(it) }?.takeIf { it.isActive } ?: return null
        val s = Session(u.id, u.clinicId, u.fullName, u.username, com.medinest.professional.core.model.StaffRole.valueOf(u.role), u.isAdministrator)
        return s.takeIf { it.has(Permission.USE_AI) && it.has(Permission.VIEW_CLINICAL_NOTES) }
    }

    suspend fun autoExplainLabReport(reportId: String, actor: Session): String? =
        if (dao.labAnalysisCount(reportId) > 0) null else silent.labExplanation(actor, reportId, auto = true)

    /**
     * Summarizes a non-lab report (radiology, ultrasound, letters) from its OCR text. Identifiers known to MediNest
     * (name, patient number, phone, email, address, date of birth) are removed before anything is sent.
     */
    suspend fun autoSummarizeDocument(documentId: String, actor: Session): String? {
        if (dao.documentAnalysisCount(documentId) > 0) return null
        val d = documents.get(documentId) ?: return null
        val p = requirePatient(actor, d.patientId)
        val (url, token) = connection()
        if (dao.latestConsent(p.id, ConsentType.AI_SHARING.name, provider)?.granted != true) return null
        val pages = documents.text(d.id)
        if (pages.isEmpty()) return null
        val raw = pages.sortedBy { it.page }.joinToString("\n\n") { "[page ${it.page}]\n${it.text}" }
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        val clean = Redactor.redact(raw, Redactor.Identifiers(p.fullName, formatPatientNumber(p.patientNumber), p.phone, p.email, p.address, dob))
        val category = runCatching { com.medinest.professional.core.model.DocumentCategory.valueOf(d.category).label }.getOrDefault("Medical document")
        val date = d.reportDate?.let { LocalDate.ofEpochDay(it).toString() }
        val question = DocumentSummaryPrompt.question(category, date, PatientAge.describe(dob, LocalDate.now(clock)), Sex.valueOf(p.sex), clean)
        val sources = listOf(ContextSource("Document", "$category (${pages.size} page${if (pages.size == 1) "" else "s"}, OCR text, identifiers removed)", date))
        return silent.analysis(actor, p, url, token, question, sources, AnalysisKind.DOCUMENT, "Report: $category", auto = true, documentId = d.id)
    }

    /** Daily patient report: what was recorded in the last day, as an AI draft for clinician review. */
    suspend fun dailyPatientReport(patientId: String, actor: Session, day: DateRange): String? {
        val p = requirePatient(actor, patientId)
        val (url, token) = connection()
        if (dao.latestConsent(p.id, ConsentType.AI_SHARING.name, provider)?.granted != true) return null
        val ctx = contextFor(p, ContextCategory.entries.toSet(), day)
        val question = "Patient context (pseudonymized):\n${ctx.text}\n\n" + QuickAction.PERIOD.prompt +
            " Write a short daily patient report for the treating clinician: new measurements and results, changes versus earlier values, and items for professional review."
        return silent.analysis(actor, p, url, token, question, ctx.sources, AnalysisKind.DAILY, "Daily report ${day.to}", auto = true)
    }

    fun observeLabAnalyses(reportId: String): Flow<List<AiAnalysis>> = dao.observeLabAnalyses(reportId).map { l -> l.map { it.toModel() } }

    // ---------- Drafts requiring clinician review ----------

    suspend fun saveAsDraft(messageId: String, kind: String) {
        val s = requireUser()
        val m = dao.message(messageId)?.takeIf { it.role == AiRole.ASSISTANT.name } ?: throw ConflictException("Message not found")
        val conv = dao.conversation(m.conversationId) ?: throw ConflictException("Conversation not found")
        val pid = conv.patientId ?: throw ValidationException("patient", "Only patient conversations can be saved to a record")
        requirePatient(s, pid)
        tx.run {
            dao.insertAnalysis(AiAnalysisEntity(UUID.randomUUID().toString(), pid, m.id, kind, m.content, AnalysisStatus.DRAFT.name, clock.millis(), s.staffId, null, null, null, m.sources))
            audit.log(s.staffId, "AI_DRAFT_SAVED", "patient", pid)
        }
    }

    fun observeAnalyses(patientId: String): Flow<List<AiAnalysis>> = dao.observeAnalyses(patientId).map { l -> l.map { it.toModel() } }

    private fun com.medinest.professional.core.database.entity.AnalysisRow.toModel() = AiAnalysis(
        a.id, a.patientId, a.kind, a.content, AnalysisStatus.valueOf(a.status), Instant.ofEpochMilli(a.createdAt), byName,
        a.labReportId, SourceCodec.decode(a.sources), a.reviewedAt?.let { Instant.ofEpochMilli(it) }, a.documentId,
    )

    fun observePendingDrafts(): Flow<Int> = dao.observePendingCount()

    /** Only a clinician who can write clinical notes may approve or reject an AI draft. */
    suspend fun review(analysisId: String, approve: Boolean) {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val a = dao.analysis(analysisId) ?: throw ConflictException("Draft not found")
        requirePatient(s, a.patientId)
        if (a.status != AnalysisStatus.DRAFT.name) throw ConflictException("Already reviewed")
        tx.run {
            dao.updateAnalysis(a.copy(status = (if (approve) AnalysisStatus.APPROVED else AnalysisStatus.REJECTED).name, reviewedAt = clock.millis(), reviewedBy = s.staffId))
            audit.log(s.staffId, if (approve) "AI_DRAFT_APPROVED" else "AI_DRAFT_REJECTED", "patient", a.patientId)
        }
    }
}
