package com.medinest.professional.core.data

import com.medinest.professional.core.ai.AiModelInfo
import com.medinest.professional.core.ai.AiOrchestrator
import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.ai.CredentialCheck
import com.medinest.professional.core.ai.ByokProvider
import com.medinest.professional.core.network.EndpointGuard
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

/** Bring-your-own-key management for every BYOK provider. Every key change is audited (never the key itself). */
@Singleton
class ByokRepository(
    private val hub: AiOrchestrator,
    private val settings: OpenRouterSettingsSource,
    private val vault: CredentialStore,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val dao: com.medinest.professional.core.database.dao.AiDao? = null,
    private val clock: java.time.Clock = java.time.Clock.systemUTC(),
    @Suppress("UNUSED_PARAMETER") marker: Unit = Unit,
) {
    @Inject constructor(
        hub: AiOrchestrator, settings: OpenRouterSettingsSource, vault: CredentialStore, sessions: SessionManager, audit: AuditLogger,
        dao: com.medinest.professional.core.database.dao.AiDao, clock: java.time.Clock,
    ) : this(hub, settings, vault, sessions, audit, dao, clock, Unit)

    private suspend fun record(provider: String, c: CredentialCheck) {
        sessions.current()?.let { settings.setLastCheck(it.staffId, provider, com.medinest.professional.core.ai.LastCheck(c.ok, c.message, clock.millis())) }
    }

    suspend fun lastCheck(provider: String): com.medinest.professional.core.ai.LastCheck? = settings.lastCheck(sessions.require(Permission.USE_AI).staffId, provider)

    data class ProviderSummary(val id: String, val name: String, val configured: Boolean, val enabled: Boolean, val detail: String?, val models: List<String>, val sendsDataOffDevice: Boolean)

    /** Status of every provider for this account (AI settings list). Failures show as "not configured", never crash. */
    suspend fun providers(): List<ProviderSummary> {
        val s = sessions.require(Permission.USE_AI)
        return hub.all().map { p ->
            val st = runCatching { p.status() }.getOrNull()
            ProviderSummary(p.id, p.displayName, st?.configured == true, st?.enabled == true, st?.detail,
                if (p is ByokProvider) settings.models(s.staffId, p.id) else emptyList(), p.sendsDataOffDevice)
        }
    }

    /** Answers, tokens and reported cost per provider for this account over [days]. */
    suspend fun usage(days: Int = 30): List<com.medinest.professional.core.database.entity.ProviderUsageRow> {
        val s = sessions.require(Permission.USE_AI)
        return dao?.usageByProvider(s.staffId, clock.millis() - days * 86_400_000L).orEmpty()
    }

    val byokAllowed: Flow<Boolean> get() = settings.byokAllowed

    private fun byok(provider: String): ByokProvider =
        hub.provider(provider) as? ByokProvider ?: throw ValidationException("provider", "This provider does not use a personal key")

    private fun ref(provider: String) = sessions.require(Permission.USE_AI).let { CredentialRef(it.clinicId, it.staffId, provider) }

    fun maskedKey(provider: String = AiProviders.OPENROUTER): String = Credentials.mask(vault.get(ref(provider)))

    suspend fun endpoint(): String? = settings.endpoint(sessions.require(Permission.USE_AI).staffId)

    /** Custom endpoints must be public HTTPS addresses; see EndpointGuard. */
    suspend fun saveEndpoint(url: String) {
        val s = sessions.require(Permission.USE_AI)
        val ok = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { EndpointGuard.validate(url) }
        } catch (e: IllegalArgumentException) { throw ValidationException("endpoint", e.message ?: "Invalid address") }
        settings.setEndpoint(s.staffId, ok.toString())
        audit.log(s.staffId, "BYOK_ENDPOINT_SAVED", "staff", s.staffId)
    }

    /** Checks the key with the provider first and stores it only if accepted. */
    suspend fun saveKey(key: String, provider: String = AiProviders.OPENROUTER): CredentialCheck {
        val s = sessions.require(Permission.USE_AI)
        if (!settings.byokAllowed.first()) throw ValidationException("key", "Your clinic administrator has turned off personal AI keys")
        // Keys copied from web pages or password managers often carry invisible characters (zero-width spaces,
        // byte-order marks, non-breaking spaces); providers then reject an otherwise correct key.
        val k = key.filterNot { it.isWhitespace() || it == '\u200B' || it == '\u200C' || it == '\u200D' || it == '\uFEFF' || it == '\u00A0' || it.isISOControl() }
        if (k.length < 16 || k.any { it.isWhitespace() }) throw ValidationException("key", "This does not look like an API key")
        val check = byok(provider).check(k)
        record(provider, check)
        if (check.ok) {
            vault.put(ref(provider), k)
            audit.log(s.staffId, "BYOK_KEY_SAVED_${provider.uppercase()}", "staff", s.staffId)
        }
        return check
    }

    suspend fun validate(provider: String = AiProviders.OPENROUTER): CredentialCheck = byok(provider).validateCredentials().also { record(provider, it) }

    suspend fun deleteKey(provider: String = AiProviders.OPENROUTER) {
        val s = sessions.require(Permission.USE_AI)
        vault.delete(ref(provider))
        if (hub.activeProvider().id == provider && hub.provider(AiProviders.CLINIC_GATEWAY) != null) hub.select(AiProviders.CLINIC_GATEWAY)
        audit.log(s.staffId, "BYOK_KEY_DELETED_${provider.uppercase()}", "staff", s.staffId)
    }

    suspend fun models(refresh: Boolean, provider: String = AiProviders.OPENROUTER): List<AiModelInfo> {
        sessions.require(Permission.USE_AI)
        return byok(provider).load(refresh)
    }

    suspend fun selectedModels(provider: String = AiProviders.OPENROUTER): List<String> = settings.models(sessions.require(Permission.USE_AI).staffId, provider)

    /** First model is used; the rest are fallbacks within the same provider only. */
    suspend fun selectModels(models: List<String>, provider: String = AiProviders.OPENROUTER) {
        val s = sessions.require(Permission.USE_AI)
        val known = byok(provider).load(false).map { it.id }.toSet()
        val clean = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.any { it !in known }) throw ValidationException("model", "Choose models from the provider's current list")
        settings.setModels(s.staffId, clean.take(4), provider)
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
    suspend fun testModel(model: String, provider: String = AiProviders.OPENROUTER): ModelTestResult {
        sessions.require(Permission.USE_AI)
        val text = StringBuilder()
        var done: AiEvent.Done? = null
        byok(provider).stream(AiRequest(model, listOf(ChatTurn(AiRole.USER, "Reply with exactly one word: OK")), maxTokens = 16)).collect { ev ->
            when (ev) { is AiEvent.Delta -> text.append(ev.text); is AiEvent.Done -> done = ev }
        }
        return ModelTestResult(text.toString().trim(), done?.model ?: model, done?.usage)
    }
}
