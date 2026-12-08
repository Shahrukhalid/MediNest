package com.medinest.professional.core.network

import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.SseParser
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** What `GET /api/v1/key` reports. Missing fields stay null; nothing is assumed. */
data class OpenRouterKeyInfo(
    val label: String?,
    val limit: Double?,
    val limitRemaining: Double?,
    val usage: Double?,
    val isFreeTier: Boolean?,
    val rateLimit: String?,
)

data class OpenRouterModel(
    val id: String,
    val name: String,
    val contextLength: Int?,
    val promptPrice: String?,
    val completionPrice: String?,
    val inputModalities: List<String>?,
    val supportedParameters: List<String>?,
) {
    /** True only when OpenRouter lists both prices as zero; null when pricing is missing. */
    val free: Boolean? get() = if (promptPrice == null || completionPrice == null) null else promptPrice.toDoubleOrNull() == 0.0 && completionPrice.toDoubleOrNull() == 0.0
}

/**
 * OpenRouter API with the user's own key (Mode B). Only the fixed HTTPS endpoint is used; the key is sent in the
 * Authorization header and is never logged. Docs: https://openrouter.ai/docs
 */
@Singleton
class OpenRouterClient(private val client: OkHttpClient, private val base: HttpUrl) {
    @Inject constructor() : this(
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build(),
        "https://openrouter.ai/api/v1/".toHttpUrl(),
    )

    private fun req(path: String, key: String?) = Request.Builder().url(base.newBuilder().addPathSegments(path).build())
        .header("Accept", "application/json").header("X-Title", "MediNest Professional")
        .apply { if (key != null) header("Authorization", "Bearer $key") }

    private fun fail(r: Response, model: String? = null): Nothing = throw when (r.code) {
        401 -> AiError.Unauthorized(providerReason(r))
        402 -> AiError.InsufficientCredits()
        403 -> if (model != null) AiError.ModelUnavailable(model) else AiError.Unauthorized(providerReason(r))
        404 -> if (model != null) AiError.ModelUnavailable(model) else AiError.Upstream(404)
        429 -> AiError.RateLimited(r.header("Retry-After")?.toIntOrNull())
        else -> AiError.Upstream(r.code)
    }

    private suspend fun get(path: String, key: String?): String = withContext(Dispatchers.IO) {
        try {
            client.newCall(req(path, key).get().build()).execute().use { r -> if (!r.isSuccessful) fail(r); r.body?.string().orEmpty() }
        } catch (e: IOException) { throw AiError.Network(e.message ?: "I/O error") }
    }

    suspend fun keyInfo(key: String): OpenRouterKeyInfo = parseKeyInfo(get("key", key))

    /** Raw model catalogue, so it can be cached exactly as received. */
    suspend fun modelsRaw(key: String?): String = get("models", key)

    fun chat(key: String, model: String, messages: List<ChatTurn>, jsonMode: Boolean = false, maxTokens: Int? = null): Flow<AiEvent> = callbackFlow {
        val body = JSONObject().put("model", model).put("stream", true)
            .put("messages", JSONArray(messages.map { JSONObject().put("role", it.role.name.lowercase()).put("content", it.content) }))
            .put("usage", JSONObject().put("include", true))
            .put("temperature", 0.2)
            .apply {
                if (jsonMode) put("response_format", JSONObject().put("type", "json_object"))
                if (maxTokens != null) put("max_tokens", maxTokens)
            }
            .toString().toRequestBody("application/json".toMediaType())
        val call = client.newCall(req("chat/completions", key).header("Accept", "text/event-stream").post(body).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close(if (call.isCanceled()) null else AiError.Network(e.message ?: "I/O error")) }
            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    try {
                        if (!r.isSuccessful) fail(r, model)
                        val source = r.body?.source() ?: throw AiError.Upstream(r.code)
                        var usedModel = model
                        var usage: Usage? = null
                        while (!source.exhausted()) {
                            val line = source.readUtf8Line() ?: break
                            val chunk = SseParser.parseLine(line) ?: continue
                            chunk.error?.let { throw AiError.Upstream(502) }
                            chunk.model?.let { usedModel = it }
                            chunk.usage?.let { usage = it }
                            chunk.delta?.let { trySend(AiEvent.Delta(it)) }
                            if (chunk.done) break
                        }
                        trySend(AiEvent.Done(usedModel, usage))
                        close()
                    } catch (e: AiError) { close(e) } catch (e: IOException) { close(if (call.isCanceled()) null else AiError.Network(e.message ?: "stream interrupted")) }
                }
            }
        })
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    companion object {
        fun parseKeyInfo(raw: String): OpenRouterKeyInfo {
            val d = JSONObject(raw).optJSONObject("data") ?: JSONObject()
            fun dbl(k: String) = if (d.has(k) && !d.isNull(k)) d.optDouble(k) else null
            val rl = d.optJSONObject("rate_limit")?.let { r -> listOfNotNull(r.optString("requests").takeIf { it.isNotBlank() }, r.optString("interval").takeIf { it.isNotBlank() }).joinToString(" per ").ifBlank { null } }
            return OpenRouterKeyInfo(
                d.optString("label").takeIf { it.isNotBlank() }, dbl("limit"), dbl("limit_remaining"), dbl("usage"),
                if (d.has("is_free_tier")) d.optBoolean("is_free_tier") else null, rl,
            )
        }

        fun parseModels(raw: String): List<OpenRouterModel> {
            val arr = JSONObject(raw).optJSONArray("data") ?: return emptyList()
            fun strings(a: JSONArray?) = a?.let { x -> (0 until x.length()).map { x.optString(it) }.filter { it.isNotBlank() } }
            return (0 until arr.length()).mapNotNull { i ->
                val m = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = m.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val pricing = m.optJSONObject("pricing")
                OpenRouterModel(
                    id, m.optString("name").ifBlank { id }, m.optInt("context_length").takeIf { it > 0 },
                    pricing?.optString("prompt")?.takeIf { it.isNotBlank() }, pricing?.optString("completion")?.takeIf { it.isNotBlank() },
                    strings(m.optJSONObject("architecture")?.optJSONArray("input_modalities")), strings(m.optJSONArray("supported_parameters")),
                )
            }.sortedBy { it.name.lowercase() }
        }
    }
}
