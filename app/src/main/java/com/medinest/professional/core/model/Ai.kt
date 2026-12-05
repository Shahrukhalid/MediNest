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
data class Usage(val promptTokens: Int, val completionTokens: Int)

sealed interface AiEvent {
    data class Delta(val text: String) : AiEvent
    data class Done(val model: String, val usage: Usage?) : AiEvent
}

/** Failures the assistant explains to the user; never shown as a successful answer. */
sealed class AiError(message: String) : Exception(message) {
    class Disabled : AiError("AI is turned off. An administrator can enable it in Settings.")
    class NotConfigured : AiError("The AI proxy address or access token is missing.")
    class ConsentRequired : AiError("Record the patient's consent to AI processing before sharing their data.")
    class RateLimited(val retryAfterSec: Int?) : AiError("The AI service is busy. Try again" + (retryAfterSec?.let { " in $it s" } ?: " shortly") + ".")
    class ModelUnavailable(val model: String) : AiError("Model $model is not available.")
    class Unauthorized : AiError("The AI proxy rejected the access token.")
    class Network(msg: String) : AiError("Could not reach the AI proxy: $msg")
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
data class AiAnalysis(val id: String, val patientId: String, val kind: String, val content: String, val status: AnalysisStatus, val createdAt: Instant, val reviewedByName: String?)

enum class QuickAction(val label: String, val prompt: String, val needsPatient: Boolean) {
    SUMMARY("Summarize history", "Summarize this patient's recorded medical history.", true),
    LABS("Explain latest labs", "Explain the most recent verified laboratory results, comparing with earlier values where provided.", true),
    VITALS("Vital sign trends", "Describe the trends in the recorded vital signs.", true),
    MEDS("Medication summary", "Summarize the current medication list and anything that warrants clinician review.", true),
    VISIT("Draft visit summary", "Draft a concise visit summary for clinician review based only on the provided records.", true),
    PATIENT_FRIENDLY("Patient-friendly explanation", "Write a plain-language explanation of the recorded findings suitable for the patient or caregiver.", true),
    QUESTIONS("Questions for review", "Suggest questions the clinician may want to ask or review at the next visit.", true),
    TERM("Explain a term", "Explain this medical term in plain language: ", false),
}

object PromptBuilder {
    const val SYSTEM = """You are MediNest Assistant, a clinical documentation and decision-support aid for licensed healthcare professionals.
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
        val usage = json.optJSONObject("usage")?.let { Usage(it.optInt("prompt_tokens"), it.optInt("completion_tokens")) }
        return Chunk(delta?.takeIf { it.isNotEmpty() }, json.optString("model").takeIf { it.isNotEmpty() }, usage, false, null)
    }
}
