package com.medinest.professional.core.network

import com.medinest.professional.core.data.ContextRenderer
import com.medinest.professional.core.data.PatientFacts
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.ContextCategory
import com.medinest.professional.core.model.PromptBuilder
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.SseParser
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
import org.junit.Before
import org.junit.Test

class AiTransportTest {
    private val server = MockWebServer()
    private lateinit var transport: OkHttpAiTransport
    private val base get() = server.url("/").toString()

    @Before fun setUp() { server.start(); transport = OkHttpAiTransport(OkHttpClient()) }
    @After fun tearDown() = server.shutdown()

    @Test fun sseParserHandlesOpenRouterStream() {
        assertNull(SseParser.parseLine(": OPENROUTER PROCESSING"))
        assertNull(SseParser.parseLine(""))
        assertEquals("Hel", SseParser.parseLine("""data: {"model":"m1","choices":[{"delta":{"content":"Hel"}}]}""")!!.delta)
        val last = SseParser.parseLine("""data: {"choices":[{"delta":{}}],"usage":{"prompt_tokens":12,"completion_tokens":3}}""")!!
        assertEquals(12, last.usage!!.promptTokens)
        assertTrue(SseParser.parseLine("data: [DONE]")!!.done)
        assertEquals("boom", SseParser.parseLine("""data: {"error":{"message":"boom"}}""")!!.error)
    }

    @Test fun streamsDeltasAndUsageThroughTheProxy() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                ": OPENROUTER PROCESSING\n\n" +
                    """data: {"model":"vendor/model","choices":[{"delta":{"content":"Hello "}}]}""" + "\n\n" +
                    """data: {"choices":[{"delta":{"content":"doctor"}}]}""" + "\n\n" +
                    """data: {"choices":[{"delta":{}}],"usage":{"prompt_tokens":20,"completion_tokens":2}}""" + "\n\n" +
                    "data: [DONE]\n\n",
            ),
        )
        val events = transport.chat(base, "tok", "vendor/model", listOf(ChatTurn(AiRole.USER, "hi"))).toList()
        assertEquals("Hello doctor", events.filterIsInstance<AiEvent.Delta>().joinToString("") { it.text })
        val done = events.last() as AiEvent.Done
        assertEquals(20, done.usage!!.promptTokens)
        val req = server.takeRequest()
        assertEquals("/v1/chat", req.path)
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        val body = JSONObject(req.body.readUtf8())
        assertEquals("vendor/model", body.getString("model"))
        assertFalse("the app never sends an OpenRouter key", req.headers.names().any { it.equals("X-OpenRouter-Key", true) })
    }

    @Test fun mapsErrors() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7").setBody("{}"))
        val rl = runCatching { transport.chat(base, "t", "m", emptyList()).toList() }.exceptionOrNull()
        assertTrue(rl is AiError.RateLimited && rl.retryAfterSec == 7)
        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        assertTrue(runCatching { transport.chat(base, "t", "gone", emptyList()).toList() }.exceptionOrNull() is AiError.ModelUnavailable)
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertTrue(runCatching { transport.models(base, "bad") }.exceptionOrNull() is AiError.Unauthorized)
    }

    @Test fun modelsAndConfig() = runTest {
        server.enqueue(MockResponse().setBody("""{"models":[{"id":"a/free:free","name":"A","contextLength":8192,"free":true}]}"""))
        val m = transport.models(base, "t").single()
        assertEquals("a/free:free", m.id); assertTrue(m.free); assertEquals(8192, m.contextLength)
        server.enqueue(MockResponse().setBody("""{"defaultModel":"a/free:free","fallbackModels":["b/x"]}"""))
        val c = transport.config(base, "t")
        assertEquals(listOf("b/x"), c.fallbackModels)
    }

    @Test fun contextOnlyContainsSelectedCategoriesAndNoIdentifiers() {
        val facts = PatientFacts("4 y 2 m", Sex.FEMALE, listOf("Penicillin (severe)"), listOf("Asthma (active)"), emptyList(), listOf("2026-12-01 heart rate: 110 bpm"), emptyList(), emptyList(), emptyList())
        val ctx = ContextRenderer.render(facts, setOf(ContextCategory.DEMOGRAPHICS, ContextCategory.ALLERGIES, ContextCategory.MEDICATIONS), emptyList())
        assertTrue(ctx.text.contains("Penicillin"))
        assertFalse(ctx.text.contains("Asthma"))
        assertFalse(ctx.text.contains("heart rate"))
        assertTrue(ctx.text.contains("none recorded (absence is not confirmation)"))
        val msgs = PromptBuilder.messages(ctx, listOf(ChatTurn(AiRole.SYSTEM, "x"), ChatTurn(AiRole.USER, "q1")), "q2")
        assertEquals(AiRole.SYSTEM, msgs[0].role)
        assertTrue(msgs[0].content.contains("Never invent values"))
        assertEquals("q2", msgs.last().content)
        assertEquals(1, msgs.count { it.content == "x" }.let { 1 - it }) // earlier system turns from history are dropped
    }
}
