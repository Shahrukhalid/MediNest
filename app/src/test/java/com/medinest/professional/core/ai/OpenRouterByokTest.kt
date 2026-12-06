package com.medinest.professional.core.ai

import com.medinest.professional.core.data.AuditLogger
import com.medinest.professional.core.data.ByokRepository
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.network.OpenRouterClient
import com.medinest.professional.core.security.CredentialRef
import com.medinest.professional.core.security.CredentialStore
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.testing.FakeAuditLogDao
import com.medinest.professional.testing.MutableClock
import kotlinx.coroutines.flow.MutableStateFlow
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

class OpenRouterByokTest {
    private val server = MockWebServer()
    private lateinit var client: OpenRouterClient

    private val modelsJson = """{"data":[
        {"id":"free/model:free","name":"Free Model","context_length":32768,"pricing":{"prompt":"0","completion":"0"},
         "architecture":{"input_modalities":["text","image"]},"supported_parameters":["tools","response_format"]},
        {"id":"paid/model","name":"Paid Model","pricing":{"prompt":"0.000001","completion":"0.000002"},"supported_parameters":["temperature"]},
        {"id":"bare/model"}]}"""
    private val keyJson = """{"data":{"label":"sk-or-v1-abc...xyz","limit":10,"limit_remaining":7.5,"usage":2.5,"is_free_tier":false,"rate_limit":{"requests":20,"interval":"10s"}}}"""

    private class MemoryVault : CredentialStore {
        val map = mutableMapOf<CredentialRef, String>()
        override fun put(ref: CredentialRef, secret: String) { map[ref] = secret }
        override fun get(ref: CredentialRef) = map[ref]
        override fun delete(ref: CredentialRef) { map.remove(ref) }
    }
    private class MemSettings : OpenRouterSettingsSource {
        override val byokAllowed = MutableStateFlow(true)
        val models = mutableMapOf<String, List<String>>()
        override suspend fun setByokAllowed(allowed: Boolean) { byokAllowed.value = allowed }
        override suspend fun models(staffId: String, provider: String) = models["$provider|$staffId"].orEmpty()
        override suspend fun setModels(staffId: String, models: List<String>, provider: String) { this.models["$provider|$staffId"] = models }
        val checks = mutableMapOf<String, LastCheck>()
        override suspend fun lastCheck(staffId: String, provider: String) = checks["$provider|$staffId"]
        override suspend fun setLastCheck(staffId: String, provider: String, check: LastCheck) { checks["$provider|$staffId"] = check }
    }
    private class MemCache : ModelCatalogCache {
        var raw: String? = null
        override fun read(maxAgeMs: Long, provider: String) = raw
        override fun write(raw: String, provider: String) { this.raw = raw }
    }
    private class Active : ActiveProviderSource {
        override val activeId = MutableStateFlow(AiProviders.CLINIC_GATEWAY)
        override suspend fun setActive(id: String) { activeId.value = id }
    }

    private class Gateway : AiProvider {
        override val id = AiProviders.CLINIC_GATEWAY
        override val displayName = "Gateway"
        override val sendsDataOffDevice = true
        override suspend fun status() = ProviderStatus(true, true)
        override suspend fun validateCredentials() = CredentialCheck(true, "ok")
        override suspend fun models() = emptyList<AiModelInfo>()
        override suspend fun modelChain() = listOf("m")
        override fun stream(request: AiRequest) = kotlinx.coroutines.flow.emptyFlow<AiEvent>()
        override suspend fun recipientDescription() = "gateway"
    }

    private val doctor = Session("d1", "c1", "Dr A", "dra", StaffRole.DOCTOR, true)
    private val other = Session("d2", "c1", "Dr B", "drb", StaffRole.DOCTOR, false)

    @Before fun start() { server.start(); client = OpenRouterClient(OkHttpClient(), server.url("/api/v1/")) }
    @After fun stop() = server.shutdown()

    @Test fun parsesKeyInfoModelsAndCapabilitiesWithoutGuessing() {
        val k = OpenRouterClient.parseKeyInfo(keyJson)
        assertEquals(7.5, k.limitRemaining!!, 0.0); assertEquals(false, k.isFreeTier); assertEquals("20 per 10s", k.rateLimit)
        val m = OpenRouterClient.parseModels(modelsJson).associateBy { it.id }
        val free = m.getValue("free/model:free").toInfo()
        assertEquals(true, free.free); assertEquals(true, free.capabilities.images); assertEquals(true, free.capabilities.tools); assertEquals(true, free.capabilities.structuredOutput)
        assertEquals(32768, free.capabilities.contextLength)
        val paid = m.getValue("paid/model").toInfo()
        assertEquals(false, paid.free); assertEquals(false, paid.capabilities.tools); assertNull("no architecture: unknown", paid.capabilities.images)
        val bare = m.getValue("bare/model").toInfo()
        assertNull("no pricing: unknown", bare.free); assertNull(bare.capabilities.tools)
    }

    @Test fun streamsWithTheUsersKeyReportsCostAndMapsErrors() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            "data: {\"model\":\"paid/model\",\"choices\":[{\"delta\":{\"content\":\"O\"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"K\"}}],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":1,\"cost\":0.00012}}\n\ndata: [DONE]\n\n"))
        val ev = client.chat("sk-or-v1-user-key-0000000000", "paid/model", listOf(ChatTurn(AiRole.USER, "hi")), jsonMode = true).toList()
        assertEquals("OK", ev.filterIsInstance<AiEvent.Delta>().joinToString("") { it.text })
        assertEquals(0.00012, (ev.last() as AiEvent.Done).usage!!.cost!!, 1e-9)
        val req = server.takeRequest()
        assertEquals("/api/v1/chat/completions", req.path)
        assertEquals("Bearer sk-or-v1-user-key-0000000000", req.getHeader("Authorization"))
        val body = JSONObject(req.body.readUtf8())
        assertTrue(body.getJSONObject("usage").getBoolean("include")); assertEquals("json_object", body.getJSONObject("response_format").getString("type"))

        server.enqueue(MockResponse().setResponseCode(402))
        try { client.chat("k".repeat(20), "paid/model", emptyList()).toList(); fail() } catch (e: AiError.InsufficientCredits) { }
        server.enqueue(MockResponse().setResponseCode(401))
        try { client.keyInfo("bad-key-0000000000000"); fail() } catch (e: AiError.Unauthorized) { }
        server.takeRequest(); server.takeRequest()
    }

    @Test fun keysArePerAccountCheckedBeforeSavingAndNeverAudited() = runTest {
        val vault = MemoryVault(); val settings = MemSettings(); val cache = MemCache(); val active = Active()
        val sessions = SessionManager(MutableClock(), 600_000)
        val provider = OpenRouterProvider(client, vault, sessions, settings, cache)
        val hub = AiOrchestrator(setOf(provider, Gateway()), active)
        val auditDao = FakeAuditLogDao()
        val repo = ByokRepository(hub, settings, vault, sessions, AuditLogger(auditDao, MutableClock()))
        sessions.start(doctor)

        server.enqueue(MockResponse().setResponseCode(401))
        assertFalse(repo.saveKey("sk-or-v1-rejected-key-000000").ok)
        assertTrue("rejected keys are not stored", vault.map.isEmpty())
        assertEquals("the failed check is remembered", false, repo.lastCheck(AiProviders.OPENROUTER)!!.ok)

        server.enqueue(MockResponse().setBody(keyJson))
        assertTrue(repo.saveKey("sk-or-v1-accepted-key-0000000").ok)
        assertEquals("sk-or-…0000", repo.maskedKey())
        assertTrue(provider.status().configured)

        server.enqueue(MockResponse().setBody(modelsJson))
        assertEquals(3, repo.models(refresh = false).size)
        try { repo.selectModels(listOf("not/in-list")); fail() } catch (e: ValidationException) { }
        repo.selectModels(listOf("paid/model", "free/model:free"))
        assertEquals(listOf("paid/model", "free/model:free"), provider.modelChain())
        repo.setActiveProvider(AiProviders.OPENROUTER)
        assertEquals(AiProviders.OPENROUTER, hub.ready().id)
        assertEquals(true, repo.lastCheck(AiProviders.OPENROUTER)!!.ok)
        val list = repo.providers().associateBy { it.id }
        assertTrue(list.getValue(AiProviders.OPENROUTER).configured)
        assertEquals(listOf("paid/model", "free/model:free"), list.getValue(AiProviders.OPENROUTER).models)
        assertTrue("usage is empty without a database", repo.usage().isEmpty())

        sessions.start(other)
        assertFalse("a colleague does not get this key", provider.status().configured)

        sessions.start(doctor)
        settings.byokAllowed.value = false
        try { hub.ready(); fail() } catch (e: AiError.Disabled) { }
        try { repo.saveKey("sk-or-v1-another-key-00000000"); fail() } catch (e: ValidationException) { }
        settings.byokAllowed.value = true

        repo.deleteKey()
        assertTrue(vault.map.isEmpty())
        assertEquals("deleting the key returns to the clinic gateway", AiProviders.CLINIC_GATEWAY, active.activeId.value)
        assertTrue(auditDao.entries.value.none { e -> listOf(e.action, e.entityId.orEmpty()).any { it.contains("sk-or") } })
        assertTrue(auditDao.entries.value.any { it.action == "BYOK_KEY_SAVED_OPENROUTER" })
    }
}
