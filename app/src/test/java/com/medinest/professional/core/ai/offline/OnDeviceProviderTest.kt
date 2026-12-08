package com.medinest.professional.core.ai.offline

import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnDeviceProviderTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeRuntime : LlmRuntime {
        var loaded: String? = null
        var system: String? = null
        var history: List<ChatTurn> = emptyList()
        var prompt: String? = null
        override suspend fun load(model: File, cacheDir: File): String { loaded = model.path; return "CPU" }
        override fun generate(system: String?, history: List<ChatTurn>, prompt: String, maxTokens: Int?): Flow<String> {
            this.system = system; this.history = history; this.prompt = prompt
            return flowOf("Normal ", "", "range.")
        }
        override fun loadedPath() = loaded
        override suspend fun unload() { loaded = null }
    }

    private fun caps(ramGb: Double, thermal: Int? = null) =
        DeviceCapabilities((ramGb * 1_073_741_824).toLong(), 0, listOf("arm64-v8a"), 20L * 1_073_741_824, thermal, false)

    private fun repo(installed: Boolean, device: DeviceCapabilities, modelId: String = OfflineModelSpec.ID): ModelRepository {
        val store = ModelStore(tmp.root)
        if (installed) store.commit(tmp.newFile("m").apply { writeText("x") }, InstalledModel(modelId, store.modelFile.name, 1, "a".repeat(64), "example.org", 1L))
        return mockk {
            every { this@mockk.store } returns store
            every { device() } returns device
            every { cacheDir() } returns tmp.root
        }
    }

    @Test fun neverSendsDataOffTheDevice() {
        assertFalse(OnDeviceProvider(repo(false, caps(12.0)), FakeRuntime()).sendsDataOffDevice)
    }

    @Test fun statusReflectsInstallationAndPhone() = runTest {
        assertFalse(OnDeviceProvider(repo(false, caps(12.0)), FakeRuntime()).status().configured)
        assertTrue(OnDeviceProvider(repo(true, caps(12.0)), FakeRuntime()).status().ready)
        val weak = OnDeviceProvider(repo(true, caps(4.0)), FakeRuntime()).status()
        assertFalse(weak.enabled)
    }

    @Test fun refusesWithoutModelOrOnUnsupportedOrHotPhone() = runTest {
        val req = AiRequest(OfflineModelSpec.ID, listOf(ChatTurn(AiRole.USER, "hi")))
        suspend fun expect(p: OnDeviceProvider, type: Class<*>) {
            try { p.stream(req).toList(); fail() } catch (e: AiError) { assertTrue(type.isInstance(e)) }
        }
        expect(OnDeviceProvider(repo(false, caps(12.0)), FakeRuntime()), AiError.NotConfigured::class.java)
        expect(OnDeviceProvider(repo(true, caps(4.0)), FakeRuntime()), AiError.Disabled::class.java)
        expect(OnDeviceProvider(repo(true, caps(12.0, thermal = 4)), FakeRuntime()), AiError.RateLimited::class.java)
    }

    @Test fun streamsWithSystemHistoryAndLastQuestion() = runTest {
        val rt = FakeRuntime()
        val p = OnDeviceProvider(repo(true, caps(12.0)), rt)
        val events = p.stream(AiRequest(OfflineModelSpec.ID, listOf(
            ChatTurn(AiRole.SYSTEM, "Be careful."),
            ChatTurn(AiRole.USER, "q1"), ChatTurn(AiRole.ASSISTANT, "a1"), ChatTurn(AiRole.USER, "q2"),
        ))).toList()
        assertEquals("Be careful.", rt.system)
        assertEquals(listOf("q1", "a1"), rt.history.map { it.content })
        assertEquals("q2", rt.prompt)
        assertTrue(rt.loaded!!.endsWith(OfflineModelSpec.FILE_EXT))
        assertEquals(listOf(AiEvent.Delta("Normal "), AiEvent.Delta("range."), AiEvent.Done(OfflineModelSpec.ID, null)), events)
    }

    @Test fun lighterModelRunsWhereMedGemmaCannot() = runTest {
        val req = AiRequest("x", listOf(ChatTurn(AiRole.USER, "hi")))
        val light = OnDeviceProvider(repo(true, caps(5.6), OfflineModels.GEMMA_E2B.id), FakeRuntime())
        assertTrue(light.status().ready)
        assertEquals(listOf(OfflineModels.GEMMA_E2B.id), light.modelChain())
        assertEquals(AiEvent.Done(OfflineModels.GEMMA_E2B.id, null), light.stream(req).toList().last())
        val heavy = OnDeviceProvider(repo(true, caps(5.6), OfflineModels.MEDGEMMA.id), FakeRuntime())
        assertFalse(heavy.status().enabled)
        try { heavy.stream(req).toList(); fail() } catch (e: AiError.Disabled) { }
    }

    @Test fun benchmarkMeasuresFirstTextAndSpeed() = runTest {
        val times = ArrayDeque(listOf(0L, 2_000L, 3_000L, 3_000L))
        val r = OnDeviceBenchmark.run(OnDeviceProvider(repo(true, caps(12.0)), FakeRuntime())) { times.removeFirst() }
        assertEquals(2_000L, r.firstTextMs)
        assertEquals(13, r.chars)
        assertEquals(13.0, r.charsPerSecond, 0.01)
    }
}
