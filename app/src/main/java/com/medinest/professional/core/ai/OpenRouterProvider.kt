package com.medinest.professional.core.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.network.OpenRouterClient
import com.medinest.professional.core.network.OpenRouterModel
import com.medinest.professional.core.network.OpenRouterApi
import com.medinest.professional.core.network.GeminiApi
import com.medinest.professional.core.network.OpenAiApi
import com.medinest.professional.core.network.AnthropicApi
import com.medinest.professional.core.network.OpenAiCompatibleApi
import com.medinest.professional.core.network.ProviderApi
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.medinest.professional.core.security.CredentialRef
import com.medinest.professional.core.security.CredentialStore
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Per-account model choice and the clinic's BYOK policy. Keys themselves live only in the credential vault. */
interface OpenRouterSettingsSource {
    val byokAllowed: Flow<Boolean>
    suspend fun setByokAllowed(allowed: Boolean)
    suspend fun models(staffId: String, provider: String = AiProviders.OPENROUTER): List<String>
    suspend fun setModels(staffId: String, models: List<String>, provider: String = AiProviders.OPENROUTER)
    /** Base URL of a custom OpenAI-compatible endpoint (validated before saving). */
    suspend fun endpoint(staffId: String): String? = null
    suspend fun setEndpoint(staffId: String, url: String?) = Unit
    /** Last key check per account and provider, shown as "last validation" (no secret is stored). */
    suspend fun lastCheck(staffId: String, provider: String): LastCheck? = null
    suspend fun setLastCheck(staffId: String, provider: String, check: LastCheck) = Unit
}

data class LastCheck(val ok: Boolean, val message: String, val at: Long)

@Singleton
class DataStoreOpenRouterSettings @Inject constructor(private val dataStore: DataStore<Preferences>) : OpenRouterSettingsSource {
    private val allowed = booleanPreferencesKey("byok_allowed")
    // OpenRouter keeps the Phase D key name so existing choices survive the upgrade.
    private fun modelsKey(staffId: String, provider: String) =
        stringPreferencesKey(if (provider == AiProviders.OPENROUTER) "openrouter_models_$staffId" else "byok_models_${provider}_$staffId")
    private fun endpointKey(staffId: String) = stringPreferencesKey("byok_endpoint_$staffId")
    override val byokAllowed: Flow<Boolean> = dataStore.data.map { it[allowed] ?: true }
    override suspend fun setByokAllowed(allowed: Boolean) { dataStore.edit { it[this.allowed] = allowed } }
    override suspend fun models(staffId: String, provider: String): List<String> =
        dataStore.data.first()[modelsKey(staffId, provider)].orEmpty().split('\n').filter { it.isNotBlank() }
    override suspend fun setModels(staffId: String, models: List<String>, provider: String) {
        dataStore.edit { it[modelsKey(staffId, provider)] = models.joinToString("\n") }
    }
    private fun checkKey(staffId: String, provider: String) = stringPreferencesKey("byok_check_${provider}_$staffId")
    override suspend fun lastCheck(staffId: String, provider: String): LastCheck? =
        dataStore.data.first()[checkKey(staffId, provider)]?.split('\u001F')?.takeIf { it.size == 3 }?.let { LastCheck(it[0] == "1", it[2], it[1].toLongOrNull() ?: 0) }
    override suspend fun setLastCheck(staffId: String, provider: String, check: LastCheck) {
        dataStore.edit { it[checkKey(staffId, provider)] = listOf(if (check.ok) "1" else "0", check.at.toString(), check.message.take(200)).joinToString("\u001F") }
    }
    override suspend fun endpoint(staffId: String): String? = dataStore.data.first()[endpointKey(staffId)]
    override suspend fun setEndpoint(staffId: String, url: String?) {
        dataStore.edit { if (url == null) it.remove(endpointKey(staffId)) else it[endpointKey(staffId)] = url }
    }
}

/** Cached model catalogues (public provider data, no patient information), refreshed at most daily unless asked. */
interface ModelCatalogCache {
    fun read(maxAgeMs: Long, provider: String = AiProviders.OPENROUTER): String?
    fun write(raw: String, provider: String = AiProviders.OPENROUTER)
}

class FileModelCatalogCache @Inject constructor(@ApplicationContext private val context: Context, private val clock: Clock) : ModelCatalogCache {
    private fun file(provider: String) = File(context.cacheDir, if (provider == AiProviders.OPENROUTER) "openrouter_models.json" else "models_$provider.json")
    override fun read(maxAgeMs: Long, provider: String): String? = file(provider).takeIf { it.exists() && clock.millis() - it.lastModified() < maxAgeMs }?.readText()
    override fun write(raw: String, provider: String) { file(provider).writeText(raw) }
}

fun OpenRouterModel.toInfo() = AiModelInfo(
    id, name, AiProviders.OPENROUTER, free,
    ModelCapabilities(
        images = inputModalities?.contains("image"),
        audio = inputModalities?.contains("audio"),
        tools = supportedParameters?.contains("tools"),
        structuredOutput = supportedParameters?.let { it.contains("structured_outputs") || it.contains("response_format") },
        streaming = true, // OpenRouter streams every chat completion over SSE
        contextLength = contextLength,
    ),
)

/**
 * A provider used with the signed-in user's own key (Modes B and C). The key is stored per clinic, account and provider
 * in the vault and decrypted only for the request; the clinic can switch personal keys off. Provider-specific
 * conversion lives in [api].
 */
open class ByokProvider(
    final override val id: String,
    final override val displayName: String,
    private val apiFor: suspend () -> ProviderApi,
    private val vault: CredentialStore,
    private val sessions: SessionManager,
    private val settings: OpenRouterSettingsSource,
    private val cache: ModelCatalogCache,
) : AiProvider {
    override val sendsDataOffDevice = true

    private fun ref(): CredentialRef? = sessions.current()?.let { CredentialRef(it.clinicId, it.staffId, id) }
    private fun key(): String? = ref()?.let { vault.get(it) }
    private fun requireKey(): String = key() ?: throw AiError.NotConfigured()

    override suspend fun status(): ProviderStatus {
        val allowed = settings.byokAllowed.first()
        val api = runCatching { apiFor() }.getOrNull()
        return ProviderStatus(configured = key() != null && api != null, enabled = allowed, detail = if (!allowed) "Turned off by the clinic administrator" else null)
    }

    override suspend fun validateCredentials(): CredentialCheck {
        val k = key() ?: return CredentialCheck(false, "No key saved")
        return check(k)
    }

    suspend fun check(key: String): CredentialCheck = apiFor().check(key)

    override suspend fun models(): List<AiModelInfo> = load(refresh = false)

    suspend fun load(refresh: Boolean): List<AiModelInfo> = withContext(Dispatchers.IO) {
        val api = apiFor()
        val raw = (if (refresh) null else cache.read(DAY_MS, cacheName())) ?: api.modelsRaw(requireKey()).also { cache.write(it, cacheName()) }
        api.parseModels(raw).map { it.copy(providerId = id) }
    }

    /** Custom endpoints differ per account, so their catalogue is cached per account. */
    private fun cacheName() = if (id == AiProviders.CUSTOM) "${id}_${sessions.current()?.staffId}" else id

    override suspend fun modelChain(): List<String> {
        val s = sessions.current() ?: throw AiError.NotConfigured()
        return settings.models(s.staffId, id).ifEmpty { throw AiError.NotConfigured() }
    }

    override fun stream(request: AiRequest): Flow<AiEvent> = flow {
        if (!settings.byokAllowed.first()) throw AiError.Disabled()
        emitAll(apiFor().chat(requireKey(), request))
    }

    override suspend fun recipientDescription(): String {
        val model = sessions.current()?.let { settings.models(it.staffId, id).firstOrNull() }
        return apiFor().recipient() + (model?.let { " · model $it" } ?: "")
    }

    companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}

/** Mode B: OpenRouter with the user's own key. */
@Singleton
class OpenRouterProvider @Inject constructor(client: OpenRouterClient, vault: CredentialStore, sessions: SessionManager, settings: OpenRouterSettingsSource, cache: ModelCatalogCache) :
    ByokProvider(AiProviders.OPENROUTER, "OpenRouter (your key)", { OpenRouterApi(client) }, vault, sessions, settings, cache)

/** Mode C: Google Gemini API with the user's own key. */
@Singleton
class GeminiProvider @Inject constructor(vault: CredentialStore, sessions: SessionManager, settings: OpenRouterSettingsSource, cache: ModelCatalogCache) :
    ByokProvider(AiProviders.GEMINI, "Google Gemini (your key)", { GeminiApi() }, vault, sessions, settings, cache)

/** Mode C: OpenAI API with the user's own key. */
@Singleton
class OpenAiProvider @Inject constructor(vault: CredentialStore, sessions: SessionManager, settings: OpenRouterSettingsSource, cache: ModelCatalogCache) :
    ByokProvider(AiProviders.OPENAI, "OpenAI (your key)", { OpenAiApi() }, vault, sessions, settings, cache)

/** Mode C: Anthropic API with the user's own key. */
@Singleton
class AnthropicProvider @Inject constructor(vault: CredentialStore, sessions: SessionManager, settings: OpenRouterSettingsSource, cache: ModelCatalogCache) :
    ByokProvider(AiProviders.ANTHROPIC, "Anthropic (your key)", { AnthropicApi() }, vault, sessions, settings, cache)

/** Mode C: any OpenAI-compatible HTTPS endpoint the user configures (checked by [EndpointGuard] when saved). */
@Singleton
class CustomEndpointProvider @Inject constructor(vault: CredentialStore, sessions: SessionManager, settings: OpenRouterSettingsSource, cache: ModelCatalogCache) :
    ByokProvider(AiProviders.CUSTOM, "Custom endpoint (your key)", {
        val s = sessions.current() ?: throw AiError.NotConfigured()
        val url = settings.endpoint(s.staffId)?.toHttpUrlOrNull() ?: throw AiError.NotConfigured()
        OpenAiCompatibleApi(url, "Custom endpoint (${url.host})")
    }, vault, sessions, settings, cache)
