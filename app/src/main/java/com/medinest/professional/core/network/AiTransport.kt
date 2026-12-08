package com.medinest.professional.core.network

import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiModel
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.ProxyConfig
import com.medinest.professional.core.model.SseParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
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

/** Talks only to the clinic's MediNest proxy (never directly to OpenRouter). */
interface AiTransport {
    suspend fun config(baseUrl: String, token: String): ProxyConfig
    suspend fun models(baseUrl: String, token: String): List<AiModel>
    /** Streams the answer. Cancelling the collecting coroutine cancels the HTTP call (and the proxy aborts upstream). */
    fun chat(baseUrl: String, token: String, model: String, messages: List<ChatTurn>): Flow<AiEvent>
}

@Singleton
class OkHttpAiTransport(private val client: OkHttpClient) : AiTransport {
    @Inject constructor() : this(
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build(),
    )

    private fun url(base: String, path: String) = base.trimEnd('/') + path

    private fun request(base: String, token: String, path: String) =
        Request.Builder().url(url(base, path)).header("Authorization", "Bearer $token").header("Accept", "application/json")

    private fun fail(r: Response, model: String? = null): Nothing = throw when (r.code) {
        401, 403 -> if (r.code == 403 && model != null) AiError.ModelUnavailable(model) else AiError.Unauthorized(providerReason(r))
        404 -> if (model != null) AiError.ModelUnavailable(model) else AiError.Upstream(404)
        429 -> AiError.RateLimited(r.header("Retry-After")?.toIntOrNull())
        else -> AiError.Upstream(r.code)
    }

    private suspend fun getJson(base: String, token: String, path: String): JSONObject = withContext(Dispatchers.IO) {
        try {
            client.newCall(request(base, token, path).get().build()).execute().use { r ->
                if (!r.isSuccessful) fail(r)
                JSONObject(r.body?.string().orEmpty())
            }
        } catch (e: IOException) { throw AiError.Network(e.message ?: "I/O error") }
    }

    override suspend fun config(baseUrl: String, token: String): ProxyConfig {
        val j = getJson(baseUrl, token, "/v1/config")
        val fb = j.optJSONArray("fallbackModels")
        return ProxyConfig(j.optString("defaultModel"), fb?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty())
    }

    override suspend fun models(baseUrl: String, token: String): List<AiModel> {
        val arr = getJson(baseUrl, token, "/v1/models").optJSONArray("models") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            AiModel(m.getString("id"), m.optString("name", m.getString("id")), m.optInt("contextLength").takeIf { it > 0 }, m.optBoolean("free"))
        }
    }

    override fun chat(baseUrl: String, token: String, model: String, messages: List<ChatTurn>): Flow<AiEvent> = callbackFlow {
        val body = JSONObject()
            .put("model", model)
            .put("messages", JSONArray(messages.map { JSONObject().put("role", it.role.name.lowercase()).put("content", it.content) }))
            .toString().toRequestBody("application/json".toMediaType())
        val call = client.newCall(request(baseUrl, token, "/v1/chat").header("Accept", "text/event-stream").post(body).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                close(if (call.isCanceled()) null else AiError.Network(e.message ?: "I/O error"))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r ->
                    try {
                        if (!r.isSuccessful) fail(r, model)
                        val source = r.body?.source() ?: throw AiError.Upstream(r.code)
                        var usedModel = model
                        var usage: com.medinest.professional.core.model.Usage? = null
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
                    } catch (e: AiError) {
                        close(e)
                    } catch (e: IOException) {
                        close(if (call.isCanceled()) null else AiError.Network(e.message ?: "stream interrupted"))
                    }
                }
            }
        })
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)
}
