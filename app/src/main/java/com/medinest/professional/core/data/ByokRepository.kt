package com.medinest.professional.core.data

import com.medinest.professional.core.ai.AiModelInfo
import com.medinest.professional.core.ai.AiOrchestrator
import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.ai.CredentialCheck
import com.medinest.professional.core.ai.OpenRouterProvider
import com.medinest.professional.core.ai.OpenRouterSettingsSource
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Usage
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.CredentialRef
import com.medinest.professional.core.security.CredentialStore
import com.medinest.professional.core.security.Credentials
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class ModelTestResult(val reply: String, val model: String, val usage: Usage?)

/** Bring-your-own-key management for OpenRouter. Every key change is audited (never the key itself). */
@Singleton
class ByokRepository @Inject constructor(
    private val openRouter: OpenRouterProvider,
    private val settings: OpenRouterSettingsSource,
    private val vault: CredentialStore,
    private val hub: AiOrchestrator,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
) {
    val byokAllowed: Flow<Boolean> get() = settings.byokAllowed

    private fun ref() = sessions.require(Permission.USE_AI).let { CredentialRef(it.clinicId, it.staffId, AiProviders.OPENROUTER) }

    fun maskedKey(): String = Credentials.mask(vault.get(ref()))

    /** Checks the key with OpenRouter first and stores it only if accepted. */
    suspend fun saveKey(key: String): CredentialCheck {
        val s = sessions.require(Permission.USE_AI)
        if (!settings.byokAllowed.first()) throw ValidationException("key", "Your clinic administrator has turned off personal AI keys")
        val k = key.trim()
        if (k.length < 20 || k.any { it.isWhitespace() }) throw ValidationException("key", "This does not look like an OpenRouter API key")
        val check = openRouter.check(k)
        if (check.ok) {
            vault.put(ref(), k)
            audit.log(s.staffId, "BYOK_KEY_SAVED", "staff", s.staffId)
        }
        return check
    }

    suspend fun validate(): CredentialCheck = openRouter.validateCredentials()

    suspend fun deleteKey() {
        val s = sessions.require(Permission.USE_AI)
        vault.delete(ref())
        if (hub.activeProvider().id == AiProviders.OPENROUTER) hub.select(AiProviders.CLINIC_GATEWAY)
        audit.log(s.staffId, "BYOK_KEY_DELETED", "staff", s.staffId)
    }

    suspend fun models(refresh: Boolean): List<AiModelInfo> {
        sessions.require(Permission.USE_AI)
        return openRouter.load(refresh)
    }

    suspend fun selectedModels(): List<String> = settings.models(sessions.require(Permission.USE_AI).staffId)

    /** First model is used; the rest are fallbacks within OpenRouter only. */
    suspend fun selectModels(models: List<String>) {
        val s = sessions.require(Permission.USE_AI)
        val known = openRouter.load(false).map { it.id }.toSet()
        val clean = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.any { it !in known }) throw ValidationException("model", "Choose models from the current OpenRouter list")
        settings.setModels(s.staffId, clean.take(4))
    }

    suspend fun activeProviderId(): String = hub.activeProvider().id

    /** Explicit user choice. Switching never happens automatically. */
    suspend fun setActiveProvider(id: String) {
        val s = sessions.require(Permission.USE_AI)
        hub.select(id)
        audit.log(s.staffId, "AI_PROVIDER_SELECTED_$id".uppercase(), "staff", s.staffId)
    }

    suspend fun setByokAllowed(allowed: Boolean) {
        val s = sessions.require(Permission.CONFIGURE_AI)
        settings.setByokAllowed(allowed)
        audit.log(s.staffId, if (allowed) "BYOK_ALLOWED" else "BYOK_DISALLOWED", "clinic", s.clinicId)
    }

    /** Sends a fixed test prompt with no patient data to the chosen model. */
    suspend fun testModel(model: String): ModelTestResult {
        sessions.require(Permission.USE_AI)
        val text = StringBuilder()
        var done: AiEvent.Done? = null
        openRouter.stream(AiRequest(model, listOf(ChatTurn(AiRole.USER, "Reply with exactly one word: OK")), maxTokens = 10)).collect { ev ->
            when (ev) { is AiEvent.Delta -> text.append(ev.text); is AiEvent.Done -> done = ev }
        }
        return ModelTestResult(text.toString().trim(), done?.model ?: model, done?.usage)
    }
}
