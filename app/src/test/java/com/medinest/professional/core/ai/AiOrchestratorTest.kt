package com.medinest.professional.core.ai

import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiOrchestratorTest {
    private class Fake(override val id: String, var unavailable: Set<String> = emptySet(), var enabled: Boolean = true, var configured: Boolean = true) : AiProvider {
        val calls = mutableListOf<String>()
        override val displayName = id
        override val sendsDataOffDevice = true
        override suspend fun status() = ProviderStatus(configured, enabled)
        override suspend fun validateCredentials() = CredentialCheck(true, "ok")
        override suspend fun models() = listOf(AiModelInfo("m1", "M1", id, null, ModelCapabilities()))
        override suspend fun modelChain() = listOf("m1", "m2")
        override suspend fun recipientDescription() = id
        override fun stream(request: AiRequest): Flow<AiEvent> = flow {
            calls += request.model
            if (request.model in unavailable) throw AiError.ModelUnavailable(request.model)
            emit(AiEvent.Delta("hi")); emit(AiEvent.Done(request.model, null))
        }
    }

    private class Active(start: String) : ActiveProviderSource {
        override val activeId = MutableStateFlow(start)
        override suspend fun setActive(id: String) { activeId.value = id }
    }

    @Test fun fallbackStaysWithinTheChosenProvider() = runTest {
        val a = Fake("a", unavailable = setOf("m1", "m2")); val b = Fake("b")
        val hub = AiOrchestrator(setOf(a, b), Active("a"))
        try { hub.streamWithFallback(hub.ready(), listOf("m1", "m2"), emptyList()).toList(); fail() } catch (e: AiError.ModelUnavailable) { }
        assertEquals(listOf("m1", "m2"), a.calls)
        assertTrue("never silently uses another provider", b.calls.isEmpty())
        a.unavailable = setOf("m1"); a.calls.clear()
        val ev = hub.streamWithFallback(hub.ready(), listOf("m1", "m2"), emptyList()).toList()
        assertEquals("m2", (ev.last() as AiEvent.Done).model)
    }

    @Test fun readinessAndExplicitSelection() = runTest {
        val a = Fake("a", enabled = false); val b = Fake("b", configured = false)
        val hub = AiOrchestrator(setOf(a, b), Active("a"))
        try { hub.ready(); fail() } catch (e: AiError.Disabled) { }
        hub.select("b")
        try { hub.ready(); fail() } catch (e: AiError.NotConfigured) { }
        try { hub.select("zzz"); fail() } catch (e: IllegalArgumentException) { }
        assertEquals(listOf("a", "b"), hub.all().map { it.id })
    }
}
