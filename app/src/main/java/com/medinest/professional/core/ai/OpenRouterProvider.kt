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
    suspend fun models(staffId: String): List<String>
    suspend fun setModels(staffId: String, models: List<String>)
}

@Singleton
class DataStoreOpenRouterSettings @Inject constructor(private val dataStore: DataStore<Preferences>) : OpenRouterSettingsSource {
    private val allowed = booleanPreferencesKey("byok_allowed")
    private fun modelsKey(staffId: String) = stringPreferencesKey("openrouter_models_$staffId")
    override val byokAllowed: Flow<Boolean> = dataStore.data.map { it[allowed] ?: true }
    override suspend fun setByokAllowed(allowed: Boolean) { dataStore.edit { it[this.allowed] = allowed } }
    override suspend fun models(staffId: String): List<String> = dataStore.data.first()[modelsKey(staffId)].orEmpty().split('\n').filter { it.isNotBlank() }
    override suspend fun setModels(staffId: String, models: List<String>) { dataStore.edit { it[modelsKey(staffId)] = models.joinToString("\n") } }
}

/** Cached model catalogue (public data, no patient information), refreshed at most daily unless the user asks. */
interface ModelCatalogCache {
    fun read(maxAgeMs: Long): String?
    fun write(raw: String)
}

class FileModelCatalogCache @Inject constructor(@ApplicationContext private val context: Context, private val clock: Clock) : ModelCatalogCache {
    private val file get() = File(context.cacheDir, "openrouter_models.json")
    override fun read(maxAgeMs: Long): String? = file.takeIf { it.exists() && clock.millis() - it.lastModified() < maxAgeMs }?.readText()
    override fun write(raw: String) { file.writeText(raw) }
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
 * Mode B: OpenRouter with the signed-in user's own key. The key is stored per clinic and account in the vault and
 * decrypted only for the request. The clinic can switch BYOK off.
 */
@Singleton
class OpenRouterProvider @Inject constructor(
    private val client: OpenRouterClient,
    private val vault: CredentialStore,
    private val sessions: SessionManager,
    private val settings: OpenRouterSettingsSource,
    private val cache: ModelCatalogCache,
) : AiProvider {
    override val id = AiProviders.OPENROUTER
    override val displayName = "OpenRouter (your key)"
    override val sendsDataOffDevice = true

    private fun ref(): CredentialRef? = sessions.current()?.let { CredentialRef(it.clinicId, it.staffId, id) }
    private fun key(): String? = ref()?.let { vault.get(it) }
    private fun requireKey(): String = key() ?: throw AiError.NotConfigured()

    override suspend fun status(): ProviderStatus {
        val allowed = settings.byokAllowed.first()
        return ProviderStatus(configured = key() != null, enabled = allowed, detail = if (!allowed) "Turned off by the clinic administrator" else null)
    }

    override suspend fun validateCredentials(): CredentialCheck {
        val k = key() ?: return CredentialCheck(false, "No key saved")
        return check(k)
    }

    suspend fun check(key: String): CredentialCheck = try {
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

    override suspend fun models(): List<AiModelInfo> = load(refresh = false)

    suspend fun load(refresh: Boolean): List<AiModelInfo> = withContext(Dispatchers.IO) {
        val raw = (if (refresh) null else cache.read(DAY_MS)) ?: client.modelsRaw(key()).also { cache.write(it) }
        OpenRouterClient.parseModels(raw).map { it.toInfo() }
    }

    override suspend fun modelChain(): List<String> {
        val s = sessions.current() ?: throw AiError.NotConfigured()
        return settings.models(s.staffId).ifEmpty { throw AiError.NotConfigured() }
    }

    override fun stream(request: AiRequest): Flow<AiEvent> = flow {
        if (!settings.byokAllowed.first()) throw AiError.Disabled()
        emitAll(client.chat(requireKey(), request.model, request.messages, request.jsonMode, request.maxTokens))
    }

    override suspend fun recipientDescription(): String {
        val model = sessions.current()?.let { settings.models(it.staffId).firstOrNull() }
        return "OpenRouter (openrouter.ai), which forwards the request to the company that runs " + (model ?: "the selected model")
    }

    companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}
