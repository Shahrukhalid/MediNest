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
    fun saveKey(key: String) = run { val c = repo.saveKey(key, p); _ui.update { it.copy(check = c) }; reload() }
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
                    PasswordField(stringResource(if (ui.maskedKey.isEmpty()) R.string.byok_key_generic else R.string.byok_replace_key), key, { key = it })
                    MediNestButton(stringResource(R.string.byok_save_key), { vm.saveKey(key); key = "" }, enabled = key.isNotBlank() && !ui.busy)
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
