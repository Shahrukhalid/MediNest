package com.medinest.professional.feature.ai

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.ai.AiModelInfo
import com.medinest.professional.core.ai.CredentialCheck
import com.medinest.professional.core.data.ByokRepository
import com.medinest.professional.core.data.ModelTestResult
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ByokUi(
    val active: String = AiProviders.CLINIC_GATEWAY,
    val maskedKey: String = "",
    val check: CredentialCheck? = null,
    val models: List<AiModelInfo> = emptyList(),
    val selected: List<String> = emptyList(),
    val test: ModelTestResult? = null,
    val endpoint: String? = null,
    val lastCheck: com.medinest.professional.core.ai.LastCheck? = null,
    val busy: Boolean = false,
    val error: String? = null,
    /** Bumped after a key is accepted and stored, so the screen clears the field only on success. */
    val savedCount: Int = 0,
)

@HiltViewModel
class ByokViewModel @Inject constructor(
    private val repo: ByokRepository,
    sessions: SessionManager,
    savedState: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {
    /** The provider this screen configures (route argument); never changes which provider is active by itself. */
    val providerId: String = savedState.get<String>("id")?.takeIf { it in AiProviders.BYOK } ?: AiProviders.OPENROUTER
    val canUse = sessions.current()?.has(Permission.USE_AI) == true
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val allowed: StateFlow<Boolean> = repo.byokAllowed.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    private val _ui = MutableStateFlow(ByokUi())
    val ui: StateFlow<ByokUi> = _ui.asStateFlow()

    init { if (canUse) run { reload() } }

    private suspend fun reload() {
        _ui.update {
            it.copy(
                active = repo.activeProviderId(),
                maskedKey = repo.maskedKey(providerId),
                selected = repo.selectedModels(providerId),
                endpoint = repo.endpoint(),
                lastCheck = repo.lastCheck(providerId),
            )
        }
    }

    private val p get() = providerId

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(error = (e as? AiError)?.message ?: e.toFormError().message) }
        }
        _ui.update { it.copy(busy = false) }
    }

    fun select(id: String) = run { repo.setActiveProvider(id); reload() }
    /**
     * Checks and stores the key, then makes the provider usable in one step: if no model is chosen yet a sensible
     * default is picked from the provider's live list, and the provider becomes the active one.
     */
    fun saveKey(key: String) = run {
        val c = repo.saveKey(key, p)
        if (!c.ok) { _ui.update { it.copy(check = c, error = c.message) }; return@run }
        if (repo.selectedModels(p).isEmpty()) {
            val pick = runCatching { defaultModel(p, repo.models(false, p)) }.getOrNull()
            if (pick != null) repo.selectModels(listOf(pick), p)
        }
        if (repo.selectedModels(p).isNotEmpty()) repo.setActiveProvider(p)
        _ui.update { it.copy(check = c, savedCount = it.savedCount + 1) }
        reload()
    }
    fun useThis() = run { repo.setActiveProvider(p); reload() }
    fun saveEndpoint(url: String) = run { repo.saveEndpoint(url); reload() }
    fun validate() = run { val c = repo.validate(p); _ui.update { it.copy(check = c) }; reload() }
    fun deleteKey() = run { val id = p; repo.deleteKey(id); _ui.update { it.copy(check = null, models = emptyList()) }; reload() }
    fun loadModels(refresh: Boolean) = run { val m = repo.models(refresh, p); _ui.update { it.copy(models = m) } }
    fun toggleModel(id: String) = run {
        val cur = _ui.value.selected
        repo.selectModels(if (id in cur) cur - id else cur + id, p); reload()
    }
    fun test() = run { val m = _ui.value.selected.firstOrNull() ?: return@run; val r = repo.testModel(m, p); _ui.update { it.copy(test = r) } }
    fun setAllowed(on: Boolean) = run { repo.setByokAllowed(on) }
}

/** Dedicated configuration page for one bring-your-own-key provider. */
@Composable
fun ByokProviderScreen(vm: ByokViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val allowed by vm.allowed.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(setOf<String>()) }
    val sp = MediNestTheme.spacing
    val name = stringResource(PROVIDERS.toMap().getValue(vm.providerId))
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding),
        verticalArrangement = Arrangement.spacedBy(sp.md),
    ) {
        Text(name, style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.byok_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        if (!vm.canUse) com.medinest.professional.core.designsystem.component.ErrorState(stringResource(R.string.ai_admin_only))
        if (vm.canUse && !allowed) StatusChip(stringResource(R.string.byok_disabled_by_admin), ClinicalStatus.Info)
        ui.error?.let { com.medinest.professional.core.designsystem.component.ErrorState(it) }

        if (vm.canUse && allowed) {
            // ---- Connection
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeading(stringResource(R.string.byok_connection), Modifier.weight(1f))
                        if (ui.active == vm.providerId) StatusChip(stringResource(R.string.byok_in_use), ClinicalStatus.Healthy)
                        else if (ui.maskedKey.isNotEmpty() && ui.selected.isNotEmpty()) TextButton(onClick = vm::useThis, enabled = !ui.busy) { Text(stringResource(R.string.byok_use_this)) }
                    }
                    if (vm.providerId == AiProviders.CUSTOM) {
                        var url by remember(ui.endpoint) { mutableStateOf(ui.endpoint.orEmpty()) }
                        com.medinest.professional.core.designsystem.component.GlassTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.byok_endpoint)) })
                        Text(stringResource(R.string.byok_endpoint_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        MediNestButton(stringResource(R.string.save), { vm.saveEndpoint(url) }, kind = ButtonKind.Secondary, enabled = url.isNotBlank() && !ui.busy)
                    }
                    if (ui.maskedKey.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.byok_saved_key, ui.maskedKey), Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                        TextButton(onClick = vm::validate, enabled = !ui.busy) { Text(stringResource(R.string.byok_validate)) }
                        TextButton(onClick = vm::deleteKey, enabled = !ui.busy) { Text(stringResource(R.string.remove)) }
                    }
                    ui.lastCheck?.let { lc ->
                        Text(stringResource(if (lc.ok) R.string.byok_last_ok else R.string.byok_last_failed,
                            com.medinest.professional.feature.consultation.DATE_TIME.format(java.time.Instant.ofEpochMilli(lc.at)), lc.message),
                            style = MediNestTheme.typography.labelSmall, color = if (lc.ok) MediNestTheme.colors.success else MediNestTheme.scheme.error)
                    }
                    // Free keys: a direct link to the provider's key page, and the privacy rule that comes with them.
                    FREE_KEY_PAGES[vm.providerId]?.let { url ->
                        val uri = androidx.compose.ui.platform.LocalUriHandler.current
                        androidx.compose.material3.TextButton(onClick = { uri.openUri(url) }) { Text(stringResource(R.string.byok_get_free_key)) }
                        Text(stringResource(R.string.byok_free_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                    PasswordField(stringResource(if (ui.maskedKey.isEmpty()) R.string.byok_key_generic else R.string.byok_replace_key), key, { key = it })
                    LaunchedEffect(ui.savedCount) { if (ui.savedCount > 0) key = "" }
                    MediNestButton(if (ui.busy) stringResource(R.string.byok_checking) else stringResource(R.string.byok_save_key), { vm.saveKey(key) }, enabled = key.isNotBlank() && !ui.busy)
                    if (ui.check?.ok == true) StatusChip(ui.check!!.message, ClinicalStatus.Healthy)
                    ui.check?.let { c -> c.usage.forEach { (k, v) -> Text("$k: $v", style = MediNestTheme.typography.labelSmall) } }
                }
            }

            // ---- Models
            if (ui.maskedKey.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    SectionHeading(stringResource(R.string.byok_models))
                    Text(stringResource(R.string.byok_fallback_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    if (ui.selected.isNotEmpty()) Text(stringResource(R.string.byok_selected, ui.selected.joinToString(" → ")), style = MediNestTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        MediNestButton(stringResource(R.string.byok_load_models), { vm.loadModels(false) }, kind = ButtonKind.Secondary, enabled = !ui.busy)
                        TextButton(onClick = { vm.loadModels(true) }, enabled = !ui.busy) { Text(stringResource(R.string.byok_refresh)) }
                    }
                    if (ui.busy) com.medinest.professional.core.designsystem.component.SkeletonBlock()
                    if (ui.models.isNotEmpty()) {
                        com.medinest.professional.core.designsystem.component.GlassTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.byok_search)) })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("free", "images", "tools", "json").forEach { f ->
                                FilterChip(f in filters, { filters = if (f in filters) filters - f else filters + f }, { Text(f) })
                            }
                        }
                        val shown = ui.models.filter { m ->
                            (query.isBlank() || m.name.contains(query, true) || m.id.contains(query, true)) &&
                                ("free" !in filters || m.free == true) && ("images" !in filters || m.capabilities.images == true) &&
                                ("tools" !in filters || m.capabilities.tools == true) && ("json" !in filters || m.capabilities.structuredOutput == true)
                        }
                        Text(stringResource(R.string.byok_count, shown.size, ui.models.size), style = MediNestTheme.typography.labelSmall)
                        shown.take(60).forEach { m -> ModelRow(m, m.id in ui.selected) { vm.toggleModel(m.id) } }
                    }
                    if (ui.selected.isNotEmpty()) MediNestButton(stringResource(R.string.byok_test), vm::test, kind = ButtonKind.Secondary, enabled = !ui.busy)
                    ui.test?.let { t ->
                        Text(stringResource(R.string.byok_test_result, t.model, t.reply.ifBlank { "—" }), style = MediNestTheme.typography.bodySmall)
                        t.usage?.let { u -> Text(stringResource(R.string.byok_usage, u.promptTokens, u.completionTokens) + (u.cost?.let { " · cost %.6f".format(it) } ?: ""), style = MediNestTheme.typography.labelSmall) }
                    }
                }
            }
        }
    }
}

/** A reliable, inexpensive chat model to start with; the user can change it under Models. */
internal fun defaultModel(provider: String, models: List<AiModelInfo>): String? {
    if (models.isEmpty()) return null
    val prefs = when (provider) {
        // Free models first so a new free OpenRouter key works straight away; paid models can be chosen under Models.
        AiProviders.OPENROUTER -> listOf("meta-llama/llama-3.3-70b-instruct:free", "google/gemma-3-27b-it:free", "deepseek/deepseek-chat-v3-0324:free", "google/gemini-2.5-flash")
        AiProviders.GEMINI -> listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
        AiProviders.OPENAI -> listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4o")
        AiProviders.ANTHROPIC -> listOf("claude-haiku", "claude-3-5-haiku", "claude-sonnet")
        else -> emptyList()
    }
    prefs.forEach { want -> models.firstOrNull { it.id.removePrefix("models/") == want }?.let { return it.id } }
    prefs.forEach { want -> models.firstOrNull { it.id.contains(want) }?.let { return it.id } }
    return (models.firstOrNull { it.free == true } ?: models.first()).id
}

/** Where people create a free key (no card needed): Google AI Studio for Gemini, OpenRouter for its free models. */
internal val FREE_KEY_PAGES = mapOf(
    AiProviders.GEMINI to "https://aistudio.google.com/apikey",
    AiProviders.OPENROUTER to "https://openrouter.ai/settings/keys",
)

internal val PROVIDERS = listOf(
    AiProviders.OPENROUTER to R.string.ai_provider_openrouter,
    AiProviders.GEMINI to R.string.ai_provider_gemini,
    AiProviders.OPENAI to R.string.ai_provider_openai,
    AiProviders.ANTHROPIC to R.string.ai_provider_anthropic,
    AiProviders.CUSTOM to R.string.ai_provider_custom,
)

@Composable
private fun ModelRow(m: AiModelInfo, selected: Boolean, onToggle: () -> Unit) {
    val c = m.capabilities
    NeuCard(Modifier.fillMaxWidth(), onClick = onToggle) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MediNestTheme.typography.titleSmall)
                Text(m.id, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            if (selected) StatusChip(stringResource(R.string.byok_in_use), ClinicalStatus.Healthy)
        }
        // Only what OpenRouter reports is shown; unknown values are left out rather than guessed.
        val tags = buildList {
            when (m.free) { true -> add("free"); false -> add("paid"); null -> {} }
            c.contextLength?.let { add("${it / 1000}k context") }
            if (c.images == true) add("images")
            if (c.audio == true) add("audio")
            if (c.tools == true) add("tools")
            if (c.structuredOutput == true) add("JSON output")
        }
        if (tags.isNotEmpty()) Text(tags.joinToString(" · "), style = MediNestTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
    }
}
