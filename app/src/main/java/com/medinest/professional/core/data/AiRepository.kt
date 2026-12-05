package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.AiDao
import com.medinest.professional.core.database.dao.AnalyticsDao
import com.medinest.professional.core.database.dao.ClinicalDao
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
import com.medinest.professional.core.network.AiTransport
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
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
    fun render(f: PatientFacts, categories: Set<ContextCategory>, sources: List<ContextSource>): PatientContext {
        val parts = buildList {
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
    private val pediatric: PediatricRepository,
    private val transport: AiTransport,
    private val settings: AiSettingsSource,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private fun requireUser(): Session = sessions.require(Permission.USE_AI)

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
        dao.observeLatestConsent(patientId, ConsentType.AI_SHARING.name).map { it?.granted }

    suspend fun recordConsent(patientId: String, granted: Boolean, notes: String) {
        val s = requireUser()
        requirePatient(s, patientId)
        tx.run {
            dao.insertConsent(ConsentRecordEntity(UUID.randomUUID().toString(), patientId, ConsentType.AI_SHARING.name, granted, Validators.optionalText(notes, 300), clock.millis(), s.staffId))
            audit.log(s.staffId, if (granted) "AI_CONSENT_GRANTED" else "AI_CONSENT_WITHDRAWN", "patient", patientId)
        }
    }

    // ---------- Context ----------

    /** Builds the exact text that would be sent, plus its sources, for the clinician to preview. */
    suspend fun buildContext(patientId: String, categories: Set<ContextCategory>): PatientContext {
        val s = requireUser()
        val p = requirePatient(s, patientId)
        val sources = mutableListOf<ContextSource>()
        val today = LocalDate.now(clock)
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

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
            analytics.vitals(p.id, type).takeLast(5).map { v ->
                sources += ContextSource("Vital sign", type.lowercase().replace('_', ' '), day(v.t))
                "${day(v.t)} ${type.lowercase().replace('_', ' ')}: ${num(v.v)}${v.v2?.let { "/${num(it)}" } ?: ""} $unit"
            }
        } else emptyList()
        val labs = if (ContextCategory.LABS in categories) analytics.labTestNames(p.id).take(15).flatMap { test ->
            analytics.labSeries(p.id, com.medinest.professional.core.model.NameMatching.normalize(test)).takeLast(3).map { r ->
                val d = LocalDate.ofEpochDay(r.day).toString()
                sources += ContextSource("Lab result", test, d)
                "$d $test: ${num(r.v)} ${r.unit}" + if (r.lo != null || r.hi != null) " (lab reference ${r.lo?.let(::num) ?: ""}–${r.hi?.let(::num) ?: ""})" else " (no reference interval printed)"
            }
        } else emptyList()
        val consultations = if (ContextCategory.CONSULTATIONS in categories) clinical.observeEncountersForPatient(p.id).first()
            .filter { it.e.status == EncounterStatus.FINALIZED.name }.take(3).map { row ->
                val e = row.e
                val dx = clinical.observeDiagnoses(e.id).first().filterNot { it.enteredInError }.joinToString { "${it.description} (${it.certainty.lowercase()})" }
                sources += ContextSource("Consultation", e.chiefComplaint, day(e.encounterAt))
                "${day(e.encounterAt)}: complaint: ${e.chiefComplaint}; assessment: ${e.assessment.ifBlank { "not recorded" }}; diagnoses: ${dx.ifBlank { "none recorded" }}"
            } else emptyList()
        val growth = if (ContextCategory.GROWTH in categories && PatientAge.isChild(dob, today)) runCatching { pediatric.observeGrowth(p.id).first() }.getOrDefault(emptyList()).take(5).map { g ->
            sources += ContextSource("Growth", "WHO assessment", g.measuredOn.toString())
            "${g.measuredOn}: " + g.assessments.entries.joinToString { (ind, a) ->
                val v = when (ind) { GrowthIndicator.WEIGHT_FOR_AGE -> "${g.weightKg} kg"; GrowthIndicator.LENGTH_HEIGHT_FOR_AGE -> "${g.lengthCm} cm"; else -> "${g.headCm} cm" }
                "${ind.label} $v z=${"%.2f".format(java.util.Locale.ROOT, a.zScore)}"
            }.ifBlank { "outside WHO 0–5 y coverage" }
        } else emptyList()

        val facts = PatientFacts(PatientAge.describe(dob, today), Sex.valueOf(p.sex), allergies, conditions, medicines, vitals, labs, consultations, growth)
        return ContextRenderer.render(facts, categories, sources)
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
    fun send(conversationId: String, question: String, categories: Set<ContextCategory>): Flow<AiEvent> = flow {
        val s = requireUser()
        val q = question.trim().takeIf { it.isNotEmpty() } ?: throw ValidationException("question", "Type a question")
        if (q.length > 4000) throw ValidationException("question", "Question is too long")
        val conv = dao.conversation(conversationId)?.takeIf { it.staffId == s.staffId } ?: throw ConflictException("Conversation not found")
        val (url, token) = connection()
        val context = conv.patientId?.let { pid ->
            requirePatient(s, pid)
            if (dao.latestConsent(pid, ConsentType.AI_SHARING.name)?.granted != true) throw AiError.ConsentRequired()
            if (categories.isEmpty()) null else buildContext(pid, categories)
        }
        val history = dao.messages(conversationId).map { ChatTurn(AiRole.valueOf(it.role), it.content) }
        val chain = modelChain()
        dao.insertMessage(AiMessageEntity(UUID.randomUUID().toString(), conversationId, AiRole.USER.name, q, null, null, null, SourceCodec.encode(context?.sources.orEmpty()), clock.millis()))
        conv.patientId?.let { audit.log(s.staffId, "AI_REQUEST", "patient", it) }

        val messages = PromptBuilder.messages(context, history, q)
        for ((i, model) in chain.withIndex()) {
            var started = false
            val text = StringBuilder()
            try {
                transport.chat(url, token, model, messages).collect { ev ->
                    when (ev) {
                        is AiEvent.Delta -> { started = true; text.append(ev.text); emit(ev) }
                        is AiEvent.Done -> {
                            if (text.isNotEmpty()) {
                                dao.insertMessage(
                                    AiMessageEntity(UUID.randomUUID().toString(), conversationId, AiRole.ASSISTANT.name, text.toString(), ev.model,
                                        ev.usage?.promptTokens, ev.usage?.completionTokens, SourceCodec.encode(context?.sources.orEmpty()), clock.millis()),
                                )
                            }
                            emit(ev)
                        }
                    }
                }
                return@flow
            } catch (e: AiError.ModelUnavailable) {
                if (started || i == chain.lastIndex) throw e
            }
        }
    }

    // ---------- Drafts requiring clinician review ----------

    suspend fun saveAsDraft(messageId: String, kind: String) {
        val s = requireUser()
        val m = dao.message(messageId)?.takeIf { it.role == AiRole.ASSISTANT.name } ?: throw ConflictException("Message not found")
        val conv = dao.conversation(m.conversationId) ?: throw ConflictException("Conversation not found")
        val pid = conv.patientId ?: throw ValidationException("patient", "Only patient conversations can be saved to a record")
        requirePatient(s, pid)
        tx.run {
            dao.insertAnalysis(AiAnalysisEntity(UUID.randomUUID().toString(), pid, m.id, kind, m.content, AnalysisStatus.DRAFT.name, clock.millis(), s.staffId, null, null))
            audit.log(s.staffId, "AI_DRAFT_SAVED", "patient", pid)
        }
    }

    fun observeAnalyses(patientId: String): Flow<List<AiAnalysis>> = dao.observeAnalyses(patientId).map { l ->
        l.map { AiAnalysis(it.a.id, it.a.patientId, it.a.kind, it.a.content, AnalysisStatus.valueOf(it.a.status), Instant.ofEpochMilli(it.a.createdAt), it.byName) }
    }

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
