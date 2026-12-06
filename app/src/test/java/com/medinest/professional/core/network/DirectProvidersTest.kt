package com.medinest.professional.core.network

import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

class DirectProvidersTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val msgs = listOf(ChatTurn(AiRole.SYSTEM, "You are careful."), ChatTurn(AiRole.USER, "Hi"), ChatTurn(AiRole.ASSISTANT, "Hello"), ChatTurn(AiRole.USER, "Explain"))

    @Before fun start() = server.start()
    @After fun stop() = server.shutdown()

    private fun sse(vararg events: String) = MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events.joinToString("") { "$it\n\n" })
    private fun text(ev: List<AiEvent>) = ev.filterIsInstance<AiEvent.Delta>().joinToString("") { it.text }

    @Test fun geminiUsesItsOwnFormat() = runTest {
        val api = GeminiApi(server.url("/v1beta/"), http)
        server.enqueue(MockResponse().setBody("""{"models":[{"name":"models/gemini-x","displayName":"Gemini X","inputTokenLimit":1000000,"supportedGenerationMethods":["generateContent","streamGenerateContent"]},{"name":"models/embed-1","supportedGenerationMethods":["embedContent"]}]}"""))
        val models = api.parseModels(api.modelsRaw("gk-0000000000000000"))
        assertEquals(listOf("gemini-x"), models.map { it.id }); assertEquals(1000000, models[0].capabilities.contextLength); assertNull(models[0].capabilities.images)
        assertEquals("gk-0000000000000000", server.takeRequest().getHeader("x-goog-api-key"))

        server.enqueue(sse("""data: {"candidates":[{"content":{"parts":[{"text":"Hel"}]}}],"modelVersion":"gemini-x-001"}""",
            """data: {"candidates":[{"content":{"parts":[{"text":"lo"}]}}],"usageMetadata":{"promptTokenCount":9,"candidatesTokenCount":2}}"""))
        val ev = api.chat("gk-0000000000000000", AiRequest("gemini-x", msgs, jsonMode = true)).toList()
        assertEquals("Hello", text(ev))
        val done = ev.last() as AiEvent.Done
        assertEquals("gemini-x-001", done.model); assertEquals(9, done.usage!!.promptTokens); assertNull(done.usage!!.cost)
        val req = server.takeRequest()
        assertEquals("/v1beta/models/gemini-x:streamGenerateContent?alt=sse", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals("You are careful.", body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals(listOf("user", "model", "user"), (0 until body.getJSONArray("contents").length()).map { body.getJSONArray("contents").getJSONObject(it).getString("role") })
        assertEquals("application/json", body.getJSONObject("generationConfig").getString("responseMimeType"))

        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"status":"INVALID_ARGUMENT","message":"API key not valid"}}"""))
        assertFalse("invalid Gemini key", api.check("bad-key-000000000000").ok)
    }

    @Test fun anthropicUsesMessagesApiAndEvents() = runTest {
        val api = AnthropicApi(server.url("/v1/"), http)
        server.enqueue(sse(
            """data: {"type":"message_start","message":{"model":"claude-x","usage":{"input_tokens":12}}}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"O"}}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"K"}}""",
            """data: {"type":"message_delta","usage":{"output_tokens":3}}""",
            """data: {"type":"message_stop"}"""))
        val ev = api.chat("ak-0000000000000000", AiRequest("claude-x", msgs)).toList()
        assertEquals("OK", text(ev))
        assertEquals(12, (ev.last() as AiEvent.Done).usage!!.promptTokens); assertEquals(3, (ev.last() as AiEvent.Done).usage!!.completionTokens)
        val req = server.takeRequest()
        assertEquals("ak-0000000000000000", req.getHeader("x-api-key")); assertEquals("2023-06-01", req.getHeader("anthropic-version"))
        val body = JSONObject(req.body.readUtf8())
        assertEquals("You are careful.", body.getString("system")); assertTrue(body.getInt("max_tokens") > 0)
        assertEquals(3, body.getJSONArray("messages").length())

        server.enqueue(sse("""data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""))
        try { api.chat("ak-0000000000000000", AiRequest("claude-x", msgs)).toList(); fail() } catch (e: AiError.RateLimited) { }
        server.enqueue(MockResponse().setResponseCode(401))
        assertFalse(api.check("bad-key-000000000000").ok)
    }

    @Test fun openAiRequestsUsageAndHidesNonChatModels() = runTest {
        val api = OpenAiApi(server.url("/v1/"), http)
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"gpt-x"},{"id":"text-embedding-3-small"},{"id":"whisper-1"},{"id":"o9-mini"}]}"""))
        assertEquals(listOf("gpt-x", "o9-mini"), api.parseModels(api.modelsRaw("sk-0000000000000000")).map { it.id })
        assertEquals("Bearer sk-0000000000000000", server.takeRequest().getHeader("Authorization"))
        server.enqueue(sse("""data: {"model":"gpt-x-2026","choices":[{"delta":{"content":"Hi"}}]}""",
            """data: {"choices":[],"usage":{"prompt_tokens":4,"completion_tokens":1}}""", "data: [DONE]"))
        val ev = api.chat("sk-0000000000000000", AiRequest("gpt-x", msgs)).toList()
        assertEquals("Hi", text(ev)); assertEquals("gpt-x-2026", (ev.last() as AiEvent.Done).model)
        assertTrue(JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("stream_options").getBoolean("include_usage"))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7"))
        try { api.chat("sk-0000000000000000", AiRequest("gpt-x", msgs)).toList(); fail() } catch (e: AiError.RateLimited) { assertEquals(7, e.retryAfterSec) }
    }

    @Test fun customEndpointsMustBePublicHttps() {
        val public = { _: String -> listOf(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))) }
        val private = { _: String -> listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 5))) }
        assertEquals("https://llm.example.com/v1/", EndpointGuard.validate("https://llm.example.com/v1", public).toString())
        listOf(
            "http://llm.example.com/v1" to public, "https://user:pw@llm.example.com/v1" to public,
            "https://localhost/v1" to public, "https://router.local/v1" to public, "https://llm.example.com/v1" to private,
            "https://127.0.0.1/v1" to { _: String -> listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) }, "not a url" to public,
        ).forEach { (url, dns) ->
            try { EndpointGuard.validate(url, dns); fail("accepted $url") } catch (e: IllegalArgumentException) { }
        }
    }
}
