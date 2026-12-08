package com.medinest.professional.core.network

import com.medinest.professional.core.ai.AiModelInfo
import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.ai.CredentialCheck
import com.medinest.professional.core.ai.ModelCapabilities
import com.medinest.professional.core.ai.toInfo
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.Usage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * One adapter per AI provider (AI Hub brief, Phase E). Each adapter converts MediNest's request into that provider's own
 * format and its streamed answer back into [AiEvent]. Request shapes follow each provider's official API reference:
 *  - Gemini: x-goog-api-key header, models/{id}:streamGenerateContent?alt=sse, GET models (ai.google.dev/api)
 *  - Anthropic: x-api-key + anthropic-version 2023-06-01, POST v1/messages with stream, GET v1/models
 *  - OpenAI and compatible: Bearer key, POST chat/completions with stream_options.include_usage, GET models
 * Keys travel only in headers and are never logged.
 */
interface ProviderApi {
    suspend fun check(key: String): CredentialCheck
    /** Raw catalogue response, cached by the caller. */
    suspend fun modelsRaw(key: String): String
    fun parseModels(raw: String): List<AiModelInfo>
    fun chat(key: String, request: AiRequest): Flow<AiEvent>
    /** Named recipient for the consent dialog. */
    fun recipient(): String
}

internal val DEFAULT_HTTP: OkHttpClient by lazy {
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
}

/** The provider's error message from a JSON error body, if any (OpenAI, Anthropic, Gemini and OpenRouter all use error.message). */
internal fun providerReason(r: Response): String? = runCatching {
    val body = r.peekBody(16_384).string()
    val err = org.json.JSONObject(body).opt("error")
    when (err) {
        is org.json.JSONObject -> err.optString("message")
        is String -> err
        else -> null
    }
}.getOrNull()?.takeIf { it.isNotBlank() }

internal fun mapHttpError(r: Response, model: String?, invalidKeyCodes: Set<Int> = setOf(401)): Nothing = throw when {
    r.code in invalidKeyCodes -> AiError.Unauthorized(providerReason(r))
    r.code == 402 -> AiError.InsufficientCredits()
    r.code == 429 -> AiError.RateLimited(r.header("Retry-After")?.toIntOrNull())
    (r.code == 403 || r.code == 404) && model != null -> AiError.ModelUnavailable(model)
    r.code == 403 -> AiError.Unauthorized(providerReason(r))
    else -> AiError.Upstream(r.code)
}

internal suspend fun httpGet(client: OkHttpClient, request: Request, invalidKeyCodes: Set<Int> = setOf(401)): String = withContext(Dispatchers.IO) {
    try {
        client.newCall(request).execute().use { r -> if (!r.isSuccessful) mapHttpError(r, null, invalidKeyCodes); r.body?.string().orEmpty() }
    } catch (e: IOException) { throw AiError.Network(e.message ?: "I/O error") }
}

/** Streams an SSE response, handing each `data:` payload to [onData]. Cancelling the flow cancels the HTTP call. */
internal fun sseFlow(
    client: OkHttpClient, request: Request, model: String, invalidKeyCodes: Set<Int> = setOf(401),
    onData: (data: String, emit: (AiEvent) -> Unit, state: StreamState) -> Unit,
): Flow<AiEvent> = callbackFlow {
    val call = client.newCall(request)
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { close(if (call.isCanceled()) null else AiError.Network(e.message ?: "I/O error")) }
        override fun onResponse(call: Call, response: Response) {
            response.use { r ->
                try {
                    if (!r.isSuccessful) mapHttpError(r, model, invalidKeyCodes)
                    val source = r.body?.source() ?: throw AiError.Upstream(r.code)
                    val st = StreamState(model)
                    while (!source.exhausted() && !st.done) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        onData(data, { trySend(it) }, st)
                    }
                    trySend(AiEvent.Done(st.model, st.usage()))
                    close()
                } catch (e: AiError) { close(e) } catch (e: IOException) {
                    close(if (call.isCanceled()) null else AiError.Network(e.message ?: "stream interrupted"))
                } catch (e: org.json.JSONException) { close(AiError.Upstream(502)) }
            }
        }
    })
    awaitClose { call.cancel() }
}.flowOn(Dispatchers.IO)

class StreamState(var model: String) {
    var promptTokens: Int? = null
    var completionTokens: Int? = null
    var done = false
    fun usage(): Usage? = if (promptTokens == null && completionTokens == null) null else Usage(promptTokens ?: 0, completionTokens ?: 0)
}

private val JSON = "application/json".toMediaType()

// ---------------------------------------------------------------- OpenAI and OpenAI-compatible

/** Model ids that are clearly not chat models are hidden; everything else is listed and can be tested. */
private val NON_CHAT = Regex("embed|tts|whisper|dall-e|moderation|transcribe|realtime|image|audio|search|davinci|babbage", RegexOption.IGNORE_CASE)

open class OpenAiCompatibleApi(
    private val base: HttpUrl,
    private val label: String,
    private val client: OkHttpClient = DEFAULT_HTTP,
) : ProviderApi {
    private fun req(path: String, key: String) = Request.Builder().url(base.newBuilder().addPathSegments(path).build())
        .header("Authorization", "Bearer $key").header("Accept", "application/json")

    override suspend fun check(key: String): CredentialCheck = try {
        val n = parseModels(modelsRaw(key)).size
        CredentialCheck(true, "Key accepted by $label", mapOf("Models available" to n.toString()))
    } catch (e: AiError) { CredentialCheck(false, e.message ?: "$label error") }

    override suspend fun modelsRaw(key: String) = httpGet(client, req("models", key).get().build())

    override fun parseModels(raw: String): List<AiModelInfo> {
        val arr = JSONObject(raw).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
            .filterNot { NON_CHAT.containsMatchIn(it) }.sorted()
            // The models endpoint reports only ids: capabilities stay unknown except streaming, which chat/completions supports.
            .map { AiModelInfo(it, it, "", null, ModelCapabilities(streaming = true)) }
    }

    override fun chat(key: String, request: AiRequest): Flow<AiEvent> {
        val body = JSONObject().put("model", request.model).put("stream", true)
            .put("stream_options", JSONObject().put("include_usage", true))
            .put("messages", JSONArray(request.messages.map { JSONObject().put("role", it.role.name.lowercase()).put("content", it.content) }))
            .apply {
                if (request.jsonMode) put("response_format", JSONObject().put("type", "json_object"))
                request.maxTokens?.let { put("max_tokens", it) }
            }
        val http = req("chat/completions", key).header("Accept", "text/event-stream").post(body.toString().toRequestBody(JSON)).build()
        return sseFlow(client, http, request.model) { data, emit, st ->
            val j = JSONObject(data)
            j.optJSONObject("error")?.let { throw AiError.Upstream(502) }
            j.optString("model").takeIf { it.isNotBlank() }?.let { st.model = it }
            j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content")?.takeIf { it.isNotEmpty() }?.let { emit(AiEvent.Delta(it)) }
            j.optJSONObject("usage")?.let { u -> st.promptTokens = u.optInt("prompt_tokens"); st.completionTokens = u.optInt("completion_tokens") }
        }
    }

    override fun recipient() = label
}

class OpenAiApi(base: HttpUrl = "https://api.openai.com/v1/".toHttpUrl(), client: OkHttpClient = DEFAULT_HTTP) :
    OpenAiCompatibleApi(base, "OpenAI API (api.openai.com)", client)

// ---------------------------------------------------------------- Google Gemini

class GeminiApi(private val base: HttpUrl = "https://generativelanguage.googleapis.com/v1beta/".toHttpUrl(), private val client: OkHttpClient = DEFAULT_HTTP) : ProviderApi {
    private fun req(url: HttpUrl, key: String) = Request.Builder().url(url).header("x-goog-api-key", key).header("Accept", "application/json")
    // Gemini answers an invalid key with 400 (API_KEY_INVALID) or 403.
    private val invalid = setOf(400, 401, 403)

    override suspend fun check(key: String): CredentialCheck = try {
        val n = parseModels(modelsRaw(key)).size
        CredentialCheck(true, "Key accepted by Google Gemini", mapOf("Models available" to n.toString()))
    } catch (e: AiError) { CredentialCheck(false, e.message ?: "Gemini error") }

    override suspend fun modelsRaw(key: String) =
        httpGet(client, req(base.newBuilder().addPathSegment("models").addQueryParameter("pageSize", "200").build(), key).get().build(), invalid)

    override fun parseModels(raw: String): List<AiModelInfo> {
        val arr = JSONObject(raw).optJSONArray("models") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONObject(i) ?: return@mapNotNull null
            val methods = m.optJSONArray("supportedGenerationMethods")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            if ("generateContent" !in methods) return@mapNotNull null
            val id = m.optString("name").removePrefix("models/").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AiModelInfo(id, m.optString("displayName").ifBlank { id }, "", null,
                ModelCapabilities(streaming = "streamGenerateContent" in methods, contextLength = m.optInt("inputTokenLimit").takeIf { it > 0 }))
        }.sortedBy { it.name.lowercase() }
    }

    override fun chat(key: String, request: AiRequest): Flow<AiEvent> {
        val system = request.messages.filter { it.role == AiRole.SYSTEM }.joinToString("\n\n") { it.content }
        val body = JSONObject()
            .put("contents", JSONArray(request.messages.filter { it.role != AiRole.SYSTEM }.map {
                JSONObject().put("role", if (it.role == AiRole.ASSISTANT) "model" else "user").put("parts", JSONArray().put(JSONObject().put("text", it.content)))
            }))
            .put("generationConfig", JSONObject().put("temperature", 0.2).apply {
                if (request.jsonMode) put("responseMimeType", "application/json")
                request.maxTokens?.let { put("maxOutputTokens", it) }
            })
            .apply { if (system.isNotBlank()) put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))) }
        val url = base.newBuilder().addPathSegment("models").addPathSegment("${request.model}:streamGenerateContent").addQueryParameter("alt", "sse").build()
        val http = req(url, key).header("Accept", "text/event-stream").post(body.toString().toRequestBody(JSON)).build()
        return sseFlow(client, http, request.model, invalid) { data, emit, st ->
            val j = JSONObject(data)
            j.optJSONObject("error")?.let { throw AiError.Upstream(502) }
            j.optString("modelVersion").takeIf { it.isNotBlank() }?.let { st.model = it }
            val parts = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) for (p in 0 until parts.length()) parts.optJSONObject(p)?.optString("text")?.takeIf { it.isNotEmpty() }?.let { emit(AiEvent.Delta(it)) }
            j.optJSONObject("usageMetadata")?.let { u -> st.promptTokens = u.optInt("promptTokenCount"); st.completionTokens = u.optInt("candidatesTokenCount") }
        }
    }

    override fun recipient() = "Google Gemini API (generativelanguage.googleapis.com)"
}

// ---------------------------------------------------------------- Anthropic

class AnthropicApi(private val base: HttpUrl = "https://api.anthropic.com/v1/".toHttpUrl(), private val client: OkHttpClient = DEFAULT_HTTP) : ProviderApi {
    private fun req(path: String, key: String) = Request.Builder().url(base.newBuilder().addPathSegments(path).build())
        .header("x-api-key", key).header("anthropic-version", VERSION).header("Accept", "application/json")

    override suspend fun check(key: String): CredentialCheck = try {
        val n = parseModels(modelsRaw(key)).size
        CredentialCheck(true, "Key accepted by Anthropic", mapOf("Models available" to n.toString()))
    } catch (e: AiError) { CredentialCheck(false, e.message ?: "Anthropic error") }

    override suspend fun modelsRaw(key: String) = httpGet(client, Request.Builder()
        .url(base.newBuilder().addPathSegment("models").addQueryParameter("limit", "100").build())
        .header("x-api-key", key).header("anthropic-version", VERSION).header("Accept", "application/json").get().build())

    override fun parseModels(raw: String): List<AiModelInfo> {
        val arr = JSONObject(raw).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AiModelInfo(id, m.optString("display_name").ifBlank { id }, "", null, ModelCapabilities(streaming = true))
        }
    }

    override fun chat(key: String, request: AiRequest): Flow<AiEvent> {
        val baseSystem = request.messages.filter { it.role == AiRole.SYSTEM }.joinToString("\n\n") { it.content }
        val system = if (request.jsonMode) listOfNotNull(baseSystem.takeIf { it.isNotBlank() }, "Respond with valid JSON only.").joinToString("\n\n") else baseSystem
        val body = JSONObject().put("model", request.model).put("stream", true).put("max_tokens", request.maxTokens ?: 2048).put("temperature", 0.2)
            .put("messages", JSONArray(request.messages.filter { it.role != AiRole.SYSTEM }.map {
                JSONObject().put("role", if (it.role == AiRole.ASSISTANT) "assistant" else "user").put("content", it.content)
            }))
            .apply { if (system.isNotBlank()) put("system", system) }
        val http = req("messages", key).header("Accept", "text/event-stream").post(body.toString().toRequestBody(JSON)).build()
        return sseFlow(client, http, request.model) { data, emit, st ->
            val j = JSONObject(data)
            when (j.optString("type")) {
                "message_start" -> j.optJSONObject("message")?.let { m ->
                    m.optString("model").takeIf { it.isNotBlank() }?.let { st.model = it }
                    m.optJSONObject("usage")?.let { st.promptTokens = it.optInt("input_tokens") }
                }
                "content_block_delta" -> j.optJSONObject("delta")?.takeIf { it.optString("type") == "text_delta" }?.optString("text")?.let { emit(AiEvent.Delta(it)) }
                "message_delta" -> j.optJSONObject("usage")?.let { st.completionTokens = it.optInt("output_tokens") }
                "message_stop" -> st.done = true
                "error" -> throw if (j.optJSONObject("error")?.optString("type") == "overloaded_error") AiError.RateLimited(null) else AiError.Upstream(502)
            }
        }
    }

    override fun recipient() = "Anthropic API (api.anthropic.com)"

    companion object { const val VERSION = "2023-06-01" }
}

// ---------------------------------------------------------------- OpenRouter adapter (Phase D client)

class OpenRouterApi(private val client: OpenRouterClient) : ProviderApi {
    override suspend fun check(key: String): CredentialCheck = try {
        val i = client.keyInfo(key)
        CredentialCheck(true, "Key accepted by OpenRouter", buildMap {
            i.label?.let { put("Key", it) }
            i.isFreeTier?.let { put("Free tier", if (it) "yes" else "no") }
            put("Credit limit", i.limit?.let { "%.2f".format(it) } ?: "none set")
            i.limitRemaining?.let { put("Remaining", "%.2f".format(it)) }
            i.usage?.let { put("Used (all time)", "%.4f".format(it)) }
            i.rateLimit?.let { put("Rate limit", it) }
        })
    } catch (e: AiError) { CredentialCheck(false, e.message ?: "OpenRouter error") }

    override suspend fun modelsRaw(key: String) = client.modelsRaw(key)
    override fun parseModels(raw: String) = OpenRouterClient.parseModels(raw).map { it.toInfo() }
    override fun chat(key: String, request: AiRequest) = client.chat(key, request.model, request.messages, request.jsonMode, request.maxTokens)
    override fun recipient() = "OpenRouter (openrouter.ai), which forwards the request to the company that runs the selected model"
}

// ---------------------------------------------------------------- Custom endpoint guard

/**
 * Validates a user-entered OpenAI-compatible endpoint: HTTPS only, no credentials in the URL, and no addresses of
 * this device or private, link-local or multicast networks (to stop the app being pointed at internal services).
 * DNS names are checked at save time; DNS rebinding is out of scope and documented.
 */
object EndpointGuard {
    fun validate(raw: String, resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): HttpUrl {
        val url = raw.trim().let { if (it.endsWith("/")) it else "$it/" }.toHttpUrlOrNull() ?: throw IllegalArgumentException("Enter a valid web address")
        require(url.scheme == "https") { "Only https:// endpoints are allowed" }
        require(url.username.isEmpty() && url.password.isEmpty()) { "Do not put credentials in the address" }
        require(!url.host.equals("localhost", true) && !url.host.endsWith(".localhost", true) && !url.host.endsWith(".local", true)) { "Local addresses are not allowed" }
        val addresses = runCatching { resolve(url.host) }.getOrElse { throw IllegalArgumentException("The address could not be found") }
        require(addresses.isNotEmpty() && addresses.none { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress || it.isMulticastAddress || isUniqueLocalV6(it) }) {
            "Private or local network addresses are not allowed"
        }
        return url
    }

    private fun isUniqueLocalV6(a: InetAddress) = a is java.net.Inet6Address && (a.address[0].toInt() and 0xfe) == 0xfc
}
