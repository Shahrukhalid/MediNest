package com.medinest.professional.core.model

import java.time.Instant

data class AiSettings(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val model: String = "",
    val fallbackModels: List<String> = emptyList(),
    val hasToken: Boolean = false,
)

data class AiModel(val id: String, val name: String, val contextLength: Int?, val free: Boolean)
data class ProxyConfig(val defaultModel: String, val fallbackModels: List<String>)

enum class AiRole { SYSTEM, USER, ASSISTANT }
data class ChatTurn(val role: AiRole, val content: String)
/** Token counts and, when the provider reports it, the request cost in the provider's credits (USD for OpenRouter). */
data class Usage(val promptTokens: Int, val completionTokens: Int, val cost: Double? = null)

sealed interface AiEvent {
    data class Delta(val text: String) : AiEvent
    data class Done(val model: String, val usage: Usage?) : AiEvent
}

/** Failures the assistant explains to the user; never shown as a successful answer. */
sealed class AiError(message: String) : Exception(message) {
    class Disabled : AiError("AI isn't set up yet. Open the AI assistant to set it up in one step.")
    class NotConfigured : AiError("The AI proxy address or access token is missing.")
    class ConsentRequired : AiError("Record the patient's consent to AI processing before sharing their data.")
    /** Free cloud models may let the provider keep or train on what is sent, so they are refused for patient chats. */
    class FreeModelNotForPatients : AiError(
        "Free AI models can't be used with patient records, because free services may keep or learn from what is sent. " +
            "Use on-device AI, or choose a paid model in MediNest Assist settings. Free models still work for general questions.",
    )
    class RateLimited(val retryAfterSec: Int?) : AiError("The AI service is busy. Try again" + (retryAfterSec?.let { " in $it s" } ?: " shortly") + ".")
    class ModelUnavailable(val model: String) : AiError("Model $model is not available.")
    /** [detail] is the provider's own reason (for example "Missing scopes: api.model.read"), shown to help fix the key. */
    class Unauthorized(detail: String? = null) : AiError(
        "The AI service rejected the key or access token." + (detail?.takeIf { it.isNotBlank() }?.let { " Provider says: ${it.take(220)}" } ?: ""),
    )
    class InsufficientCredits : AiError("Your AI account has no credits left, or this key reached its spending limit.")
    class Network(msg: String) : AiError(friendly(msg)) {
        private companion object {
            fun friendly(msg: String): String {
                val host = Regex("host \"([^\"]+)\"").find(msg)?.groupValues?.get(1)
                return when {
                    host != null -> "This phone could not reach $host (no internet or DNS blocked). Check Wi-Fi or mobile data, turn off Private DNS, VPN or ad-blockers, then try again."
                    "timeout" in msg.lowercase() -> "The AI service took too long to answer. Check your connection and try again."
                    else -> "Could not reach the AI service: $msg"
                }
            }
        }
    }
    class Upstream(val code: Int) : AiError("The AI service returned an error ($code).")
}

enum class ContextCategory(val label: String) {
    DEMOGRAPHICS("Age and sex"), ALLERGIES("Allergies"), CONDITIONS("Medical conditions"), MEDICATIONS("Current medicines"),
    VITALS("Recent vital signs"), LABS("Verified lab results"), CONSULTATIONS("Recent consultations"), GROWTH("Growth (WHO z-scores)"),
}

/** A record that contributed to the shared context, shown to the clinician as the answer's sources. */
data class ContextSource(val kind: String, val description: String, val date: String?)

/** Pseudonymized, minimum-necessary context. Contains no name, patient ID, contact details or address. */
data class PatientContext(val text: String, val sources: List<ContextSource>, val categories: Set<ContextCategory>)

enum class AnalysisStatus { DRAFT, APPROVED, REJECTED }

data class AiConversation(val id: String, val patientId: String?, val title: String, val createdAt: Instant)
data class AiMessage(
    val id: String,
    val role: AiRole,
    val content: String,
    val model: String?,
    val usage: Usage?,
    val sources: List<ContextSource>,
    val createdAt: Instant,
)
data class AiAnalysis(
    val id: String,
    val patientId: String,
    val kind: String,
    val content: String,
    val status: AnalysisStatus,
    val createdAt: Instant,
    val reviewedByName: String?,
    val labReportId: String? = null,
    val sources: List<ContextSource> = emptyList(),
    val reviewedAt: Instant? = null,
    val documentId: String? = null,
)

object AnalysisKind {
    const val LAB_REPORT = "lab_report_explanation"
    const val PERIOD = "period_summary"
    const val DOCUMENT = "document_summary"
    const val DAILY = "daily_patient_report"
    const val SOAP_DRAFT = "soap_note_draft"
    const val CODING = "coding_assistance_draft"
    const val PRESCRIPTION_OCR = "prescription_ocr_draft"
    const val GROUNDED_CDS = "grounded_cds_draft"
    val AUTOMATIC = listOf(LAB_REPORT, DOCUMENT, DAILY)
}

/**
 * Removes identifiers MediNest knows about from OCR text before it is sent to AI. This is best effort: it cannot
 * catch identifiers it does not know (for example a relative's name), which is why consent is still required.
 */
object Redactor {
    data class Identifiers(val fullName: String, val patientNumber: String?, val phone: String?, val email: String?, val address: String?, val dateOfBirth: java.time.LocalDate?)

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    /** 10+ digits with at most single spaces or dashes between them: phones and ID numbers, not lab tables. */
    private val LONG_NUMBER = Regex("(?<![\\d.])\\+?\\d(?:[ -]?\\d){9,}(?![\\d.])")
    private val MN_ID = Regex("\\bMN-?\\d{1,10}\\b", RegexOption.IGNORE_CASE)

    fun redact(text: String, id: Identifiers): String {
        var t = text.take(12_000)
        id.address?.takeIf { it.length >= 6 }?.let { t = t.replace(it, "[address]", ignoreCase = true) }
        val names = (listOf(id.fullName) + id.fullName.split(Regex("\\s+"))).map { it.trim() }.filter { it.length >= 3 }.sortedByDescending { it.length }
        names.forEach { n -> t = t.replace(Regex("\\b" + Regex.escape(n) + "\\b", RegexOption.IGNORE_CASE), "[name]") }
        t = EMAIL.replace(t, "[email]")
        t = MN_ID.replace(t, "[patient-id]")
        id.patientNumber?.let { t = t.replace(it, "[patient-id]", ignoreCase = true) }
        id.dateOfBirth?.let { d ->
            listOf("yyyy-MM-dd", "dd/MM/yyyy", "d/M/yyyy", "dd-MM-yyyy", "dd.MM.yyyy", "MM/dd/yyyy", "d MMM yyyy", "dd MMM yyyy", "d MMMM yyyy")
                .map { java.time.format.DateTimeFormatter.ofPattern(it, java.util.Locale.ENGLISH).format(d) }.distinct()
                .forEach { f -> t = t.replace(f, "[date-of-birth]", ignoreCase = true) }
        }
        t = LONG_NUMBER.replace(t, "[number]") // phone numbers, national IDs, record numbers
        return t
    }
}

object DocumentSummaryPrompt {
    fun question(category: String, reportDate: String?, age: String?, sex: Sex?, redactedText: String) = buildString {
        appendLine("Summarize this ${category.lowercase()} for the treating clinician.")
        appendLine("Patient: age ${age ?: "not recorded"}, sex ${sex?.name?.lowercase() ?: "not recorded"}. Report date: ${reportDate ?: "not recorded"}.")
        appendLine("The text was extracted by OCR and may contain recognition errors; identifiers were removed. Quote values exactly as written and say when something is unreadable.")
        appendLine("Use the headings: Summary; Reported findings; Uncertainties; Suggested professional review.")
        appendLine()
        append(redactedText)
    }
}

/** Inclusive period for summaries; the clinician picks it, nothing outside it is sent (except current allergies, conditions and medicines). */
data class DateRange(val from: java.time.LocalDate, val to: java.time.LocalDate) {
    init { require(!from.isAfter(to)) { "Start date is after end date" } }
    operator fun contains(d: java.time.LocalDate) = !d.isBefore(from) && !d.isAfter(to)
}

enum class QuickAction(val label: String, val prompt: String, val needsPatient: Boolean) {
    SUMMARY("Summarize history", "Summarize this patient's recorded medical history.", true),
    SOAP_DRAFT("Draft SOAP note", "Convert the documented clinical findings or dictated consultation notes into Subjective, Objective, Assessment, and Plan draft headings for clinician review.", true),
    CODING("Coding suggestions", "Suggest candidate ICD-10 / SNOMED CT code labels strictly from documented conditions and finalized encounters, marked as non-authoritative drafts.", true),
    CDS_CHECK("Clinical decision check", "Provide source-grounded clinical review considerations, red-flag checks, and lab/medication monitoring points tied to the provided context only.", true),
    LABS("Explain latest labs", "Explain the most recent verified laboratory results, comparing with earlier values where provided.", true),
    VITALS("Vital sign trends", "Describe the trends in the recorded vital signs.", true),
    MEDS("Medication summary", "Summarize the current medication list and anything that warrants clinician review.", true),
    VISIT("Draft visit summary", "Draft a concise visit summary for clinician review based only on the provided records.", true),
    PATIENT_FRIENDLY("Patient-friendly explanation", "Write a plain-language explanation of the recorded findings suitable for the patient or caregiver.", true),
    PERIOD("Summarize selected period", "Summarize what was recorded during the selected period, in date order.", true),
    QUESTIONS("Questions for review", "Suggest questions the clinician may want to ask or review at the next visit.", true),
    TERM("Explain a term", "Explain this medical term in plain language: ", false),
}

object PromptBuilder {
    const val SYSTEM = """You are MediNest Assist, the assistant built into the MediNest app: a clinical documentation and decision-support aid for licensed healthcare professionals.
Rules:
- Use ONLY the patient context provided. If information is missing, say it is not recorded. Never invent values, dates, results or history.
- You do not diagnose, prescribe, or change doses. Offer possible explanations and considerations for the clinician to evaluate.
- Do not treat a single laboratory value as diagnostic. Interpret values only against the reference interval supplied with them.
- Do not apply adult reference ranges to children.
- Be concise. Where relevant use these headings: Summary; Available patient data; Reported measurements; Historical comparison; Possible explanations; Uncertainties; Suggested professional review.
- End with: "AI-generated draft — requires clinician review."
"""

    fun messages(context: PatientContext?, history: List<ChatTurn>, question: String): List<ChatTurn> = buildList {
        add(ChatTurn(AiRole.SYSTEM, SYSTEM))
        if (context != null) add(ChatTurn(AiRole.SYSTEM, "Patient context (pseudonymized, clinician-selected categories):\n" + context.text))
        addAll(history.filter { it.role != AiRole.SYSTEM }.takeLast(10))
        add(ChatTurn(AiRole.USER, question))
    }
}

/** Parses OpenAI-compatible server-sent events (OpenRouter streaming format). */
object SseParser {
    data class Chunk(val delta: String?, val model: String?, val usage: Usage?, val done: Boolean, val error: String?)

    fun parseLine(line: String): Chunk? {
        if (!line.startsWith("data:")) return null // comments (": OPENROUTER PROCESSING") and blank keep-alives
        val data = line.removePrefix("data:").trim()
        if (data == "[DONE]") return Chunk(null, null, null, true, null)
        val json = runCatching { org.json.JSONObject(data) }.getOrNull() ?: return null
        json.optJSONObject("error")?.let { return Chunk(null, null, null, false, it.optString("message", "error")) }
        val choice = json.optJSONArray("choices")?.optJSONObject(0)
        val delta = choice?.optJSONObject("delta")?.let { d -> if (d.isNull("content")) null else d.optString("content") }
        val usage = json.optJSONObject("usage")?.let { u -> Usage(u.optInt("prompt_tokens"), u.optInt("completion_tokens"), if (u.has("cost") && !u.isNull("cost")) u.optDouble("cost") else null) }
        return Chunk(delta?.takeIf { it.isNotEmpty() }, json.optString("model").takeIf { it.isNotEmpty() }, usage, false, null)
    }
}

/**
 * Builds the request for explaining one verified laboratory report. Inputs are verified values, the laboratory's own
 * reference interval, and changes calculated by application code. No name, patient number, contact details or
 * laboratory identity is included.
 */
object LabExplainPrompt {
    data class Row(val result: LabResult, val status: RefStatus, val change: LabMath.Change?)

    fun question(reportDate: java.time.LocalDate, age: String?, sex: Sex?, rows: List<Row>): String = buildString {
        appendLine("Explain this verified laboratory report for the treating clinician.")
        appendLine("Patient: age ${age ?: "not recorded"}, sex ${sex?.name?.lowercase() ?: "not recorded"}. Report date: $reportDate.")
        appendLine("Values were extracted, then verified by clinic staff. Comparisons with the laboratory's interval and changes were calculated by MediNest, not by you.")
        appendLine()
        rows.forEach { r ->
            val x = r.result
            append("- ${x.testName}: ${x.valueText}${if (x.unit.isNotBlank()) " ${x.unit}" else ""}")
            append(
                when {
                    x.refLow != null || x.refHigh != null -> "; laboratory interval ${x.refLow?.let(::fmt) ?: ""}–${x.refHigh?.let(::fmt) ?: ""}"
                    x.refText.isNotBlank() -> "; laboratory reference: ${x.refText}"
                    else -> "; no reference interval printed"
                },
            )
            append("; compared with interval: ${r.status.name.lowercase()}")
            if (x.labFlag.isNotBlank()) append("; laboratory flag: ${x.labFlag}")
            r.change?.let { c -> append("; previous ${fmt(c.previous)} on ${c.previousDate}, change ${if (c.delta > 0) "+" else ""}${fmt(c.delta)}${c.percent?.let { p -> " (${if (p > 0) "+" else ""}$p%)" } ?: ""}") }
            appendLine()
        }
        appendLine()
        append("Do not diagnose from single values. Note where context is missing. Use the headings: Summary; Reported measurements; Historical comparison; Possible explanations; Uncertainties; Suggested professional review.")
    }

    fun sources(reportDate: java.time.LocalDate, rows: List<Row>): List<ContextSource> =
        rows.map { ContextSource("Lab result", it.result.testName + (it.result.sourcePage?.let { p -> " (page $p)" } ?: ""), reportDate.toString()) } +
            rows.mapNotNull { r -> r.change?.let { ContextSource("Calculated change", r.result.testName, it.previousDate.toString()) } }

    private fun fmt(v: Double): String = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
}

object AiProviders {
    const val CLINIC_GATEWAY = "clinic_gateway"
    const val OPENROUTER = "openrouter"
    const val GEMINI = "gemini"
    const val OPENAI = "openai"
    const val ANTHROPIC = "anthropic"
    const val CUSTOM = "custom"
    const val ON_DEVICE = "on_device"
    val BYOK = listOf(OPENROUTER, GEMINI, OPENAI, ANTHROPIC, CUSTOM)
}

/** Parsed medication line from scanned prescription OCR text — always treated as an unverified draft. */
data class PrescriptionOcrCandidate(
    val medicineName: String,
    val strength: String?,
    val frequencyCue: String?,
    val rawLine: String,
    val provenance: String = "OCR-extracted draft — verify against original prescription before prescribing",
)

object PrescriptionOcrParser {
    private val LINE_RX = Regex("(?i)(?:rx[:\\s]+|\\d+[.)]\\s*)?([A-Za-z][A-Za-z0-9\\-\\s]{2,40}?)\\s+(\\d+(?:\\.\\d+)?\\s*(?:mg|mcg|g|ml|iu|%))\\b(.*)")
    private val FREQ_RX = Regex("(?i)\\b(OD|BD|TID|QID|HS|PRN|SOS|once daily|twice daily|thrice daily|every \\d+ ?h(?:ours?)?|at bedtime)\\b")

    fun parse(ocrText: String): List<PrescriptionOcrCandidate> = ocrText.lines().mapNotNull { raw ->
        val line = raw.trim()
        val m = LINE_RX.find(line) ?: return@mapNotNull null
        val name = m.groupValues[1].trim()
        if (name.length < 3) return@mapNotNull null
        val strength = m.groupValues[2].trim()
        val tail = m.groupValues[3].trim()
        val freq = FREQ_RX.find(tail)?.value ?: tail.takeIf { it.isNotBlank() }?.take(60)
        PrescriptionOcrCandidate(name, strength, freq, line)
    }
}
