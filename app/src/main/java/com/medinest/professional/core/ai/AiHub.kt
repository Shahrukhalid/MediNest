package com.medinest.professional.core.ai

import kotlinx.coroutines.flow.emitAll
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medinest.professional.core.data.AiSettingsSource
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiModel
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.network.AiTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/*
 * MediNest AI Hub (AI Hub brief, Phase C).
 *
 * Every inference mode (clinic gateway, OpenRouter with the user's key, direct providers, offline models) implements
 * [AiProvider]. Provider-specific request and response conversion stays inside each adapter. The rest of the app talks
 * only to [AiOrchestrator], which:
 *  - uses exactly the provider the user chose; it never switches provider on its own (fallback is limited to other
 *    models of the same provider, configured by the user);
 *  - reports problems as [AiError] so a provider failure never crashes the app;
 *  - knows nothing about patients; patient context, consent and audit stay in AiRepository.
 */

/** Unknown capability is null, never guessed. Controls for unknown or unsupported capabilities are disabled. */
data class ModelCapabilities(
    val images: Boolean? = null,
    val audio: Boolean? = null,
    val tools: Boolean? = null,
    val structuredOutput: Boolean? = null,
    val streaming: Boolean? = null,
    val contextLength: Int? = null,
)

data class AiModelInfo(val id: String, val name: String, val providerId: String, val free: Boolean?, val capabilities: ModelCapabilities)

data class ProviderStatus(val configured: Boolean, val enabled: Boolean, val detail: String? = null) {
    val ready get() = configured && enabled
}

/** Result of checking credentials with the provider itself. [usage] carries what the provider reports, if anything. */
data class CredentialCheck(val ok: Boolean, val message: String, val usage: Map<String, String> = emptyMap())

/** [jsonMode] asks for a JSON object answer; only honoured by providers and models that report structured output. */
data class AiRequest(val model: String, val messages: List<ChatTurn>, val maxTokens: Int? = null, val jsonMode: Boolean = false)

interface AiProvider {
    val id: String
    val displayName: String
    /** True when data leaves the device. Offline providers return false. */
    val sendsDataOffDevice: Boolean
    suspend fun status(): ProviderStatus
    suspend fun validateCredentials(): CredentialCheck
    suspend fun models(): List<AiModelInfo>
    suspend fun capabilities(modelId: String): ModelCapabilities? = models().firstOrNull { it.id == modelId }?.capabilities
    /** Configured model first, then the user's fallbacks for this provider. */
    suspend fun modelChain(): List<String>
    /** Streams an answer. Cancelling the collecting coroutine cancels the request. */
    fun stream(request: AiRequest): Flow<AiEvent>
    /** Recipient named in the consent dialog, e.g. "Clinic AI gateway (ai.clinic.example)". */
    suspend fun recipientDescription(): String
}

/** Mode D: the existing clinic-hosted proxy. Behaviour is unchanged from Phase 10. */
class ClinicGatewayProvider @Inject constructor(
    private val transport: AiTransport,
    private val settings: AiSettingsSource,
) : AiProvider {
    override val id = AiProviders.CLINIC_GATEWAY
    override val displayName = "Clinic AI gateway"
    override val sendsDataOffDevice = true

    private suspend fun connection(): Pair<String, String> {
        val st = settings.current()
        val token = settings.token()
        if (!st.enabled) throw AiError.Disabled()
        if (st.baseUrl.isBlank() || token.isNullOrBlank()) throw AiError.NotConfigured()
        return st.baseUrl to token
    }

    override suspend fun status(): ProviderStatus {
        val st = settings.current()
        return ProviderStatus(configured = st.baseUrl.isNotBlank() && !settings.token().isNullOrBlank(), enabled = st.enabled)
    }

    override suspend fun validateCredentials(): CredentialCheck {
        val st = settings.current()
        val token = settings.token() ?: return CredentialCheck(false, "No access token saved")
        if (st.baseUrl.isBlank()) return CredentialCheck(false, "No gateway address saved")
        return try {
            val c = transport.config(st.baseUrl, token)
            CredentialCheck(true, "Connected", mapOf("defaultModel" to c.defaultModel))
        } catch (e: AiError) { CredentialCheck(false, e.message ?: "Gateway error") }
    }

    override suspend fun models(): List<AiModelInfo> {
        val st = settings.current()
        val token = settings.token() ?: throw AiError.NotConfigured()
        if (st.baseUrl.isBlank()) throw AiError.NotConfigured()
        // The gateway only proxies streaming chat; other capabilities are not reported, so they stay unknown.
        return transport.models(st.baseUrl, token).map { AiModelInfo(it.id, it.name, id, it.free, ModelCapabilities(streaming = true, contextLength = it.contextLength)) }
    }

    override suspend fun modelChain(): List<String> {
        val st = settings.current()
        val (url, token) = connection()
        val proxy = runCatching { transport.config(url, token) }.getOrNull()
        return (listOf(st.model.ifBlank { proxy?.defaultModel.orEmpty() }) + st.fallbackModels + proxy?.fallbackModels.orEmpty())
            .filter { it.isNotBlank() }.distinct().ifEmpty { throw AiError.NotConfigured() }
    }

    override fun stream(request: AiRequest): Flow<AiEvent> = kotlinx.coroutines.flow.flow {
        val (url, token) = connection()
        emitAll(transport.chat(url, token, request.model, request.messages))
    }

    override suspend fun recipientDescription(): String {
        val host = runCatching { java.net.URI(settings.current().baseUrl).host }.getOrNull()
        return displayName + (host?.let { " ($it)" } ?: "")
    }
}

/** The user's chosen provider. Stored as an id only; credentials live in the vault. */
interface ActiveProviderSource {
    val activeId: Flow<String>
    suspend fun setActive(id: String)
}

/**
 * The choice is per account: one doctor using their own OpenRouter key does not change the provider for colleagues.
 * Without a signed-in user (background work) the clinic gateway is used.
 */
@Singleton
class DataStoreActiveProvider @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val sessions: com.medinest.professional.core.security.SessionManager,
) : ActiveProviderSource {
    private fun key(staffId: String) = stringPreferencesKey("ai_active_provider_$staffId")
    override val activeId: Flow<String> = kotlinx.coroutines.flow.combine(dataStore.data, sessions.session) { p, s ->
        // A background job acting for an account (SessionManager.actingAs) uses that account's choice too.
        (s ?: sessions.current())?.let { p[key(it.staffId)] } ?: AiProviders.CLINIC_GATEWAY
    }
    override suspend fun setActive(id: String) {
        val s = sessions.current() ?: throw com.medinest.professional.core.model.AccessDeniedException(com.medinest.professional.core.model.Permission.USE_AI)
        dataStore.edit { it[key(s.staffId)] = id }
    }
}

@Singleton
class AiOrchestrator @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards AiProvider>,
    private val active: ActiveProviderSource,
) {
    fun all(): List<AiProvider> = providers.sortedBy { it.displayName }

    fun provider(id: String): AiProvider? = providers.firstOrNull { it.id == id }

    suspend fun activeProvider(): AiProvider = provider(active.activeId.first()) ?: throw AiError.NotConfigured()

    /** Changing provider is an explicit user action; it never happens as a fallback. */
    suspend fun select(id: String) {
        require(provider(id) != null) { "Unknown provider" }
        active.setActive(id)
    }

    /** The active provider, if it is enabled and configured. */
    suspend fun ready(): AiProvider {
        val p = activeProvider()
        val st = p.status()
        if (!st.enabled) throw AiError.Disabled()
        if (!st.configured) throw AiError.NotConfigured()
        return p
    }

    /**
     * Streams from [provider], trying the next model of the same provider only when a model is unavailable before any
     * text arrived. Checks reported [ModelCapabilities] before issuing structured-output requests.
     */
    fun streamWithFallback(provider: AiProvider, chain: List<String>, messages: List<ChatTurn>, jsonMode: Boolean = false): Flow<AiEvent> = kotlinx.coroutines.flow.flow {
        for ((i, model) in chain.withIndex()) {
            var started = false
            try {
                val caps = runCatching { provider.capabilities(model) }.getOrNull()
                val effectiveJson = jsonMode && (caps?.structuredOutput != false)
                val finalMsgs = if (jsonMode && !effectiveJson) {
                    messages + ChatTurn(com.medinest.professional.core.model.AiRole.SYSTEM, "Return valid JSON matching the requested schema.")
                } else messages
                provider.stream(AiRequest(model, finalMsgs, jsonMode = effectiveJson)).collect { ev -> if (ev is AiEvent.Delta) started = true; emit(ev) }
                return@flow
            } catch (e: AiError.ModelUnavailable) {
                if (started || i == chain.lastIndex) throw e
            }
        }
    }

    /** Legacy shape for the settings screen. */
    suspend fun legacyModels(): List<AiModel> = activeProvider().models().map { AiModel(it.id, it.name, it.capabilities.contextLength, it.free == true) }
}
