package com.medinest.professional.feature.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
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
    val busy: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ByokViewModel @Inject constructor(private val repo: ByokRepository, sessions: SessionManager) : ViewModel() {
    val canUse = sessions.current()?.has(Permission.USE_AI) == true
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val allowed: StateFlow<Boolean> = repo.byokAllowed.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    private val _ui = MutableStateFlow(ByokUi())
    val ui: StateFlow<ByokUi> = _ui.asStateFlow()

    init { if (canUse) run { reload() } }

    private suspend fun reload() {
        val active = repo.activeProviderId()
        val byok = active in AiProviders.BYOK
        _ui.update {
            it.copy(
                active = active,
                maskedKey = if (byok) repo.maskedKey(active) else "",
                selected = if (byok) repo.selectedModels(active) else emptyList(),
                endpoint = repo.endpoint(),
                models = if (it.active == active) it.models else emptyList(),
                check = if (it.active == active) it.check else null,
                test = if (it.active == active) it.test else null,
            )
        }
    }

    private val p get() = _ui.value.active

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(error = (e as? AiError)?.message ?: e.toFormError().message) }
        }
        _ui.update { it.copy(busy = false) }
    }

    fun select(id: String) = run { repo.setActiveProvider(id); reload() }
    fun saveKey(key: String) = run { val c = repo.saveKey(key, p); _ui.update { it.copy(check = c) }; reload() }
    fun saveEndpoint(url: String) = run { repo.saveEndpoint(url); reload() }
    fun validate() = run { val c = repo.validate(p); _ui.update { it.copy(check = c) } }
    fun deleteKey() = run { val id = p; repo.deleteKey(id); _ui.update { it.copy(check = null, models = emptyList()) }; reload() }
    fun loadModels(refresh: Boolean) = run { val m = repo.models(refresh, p); _ui.update { it.copy(models = m) } }
    fun toggleModel(id: String) = run {
        val cur = _ui.value.selected
        repo.selectModels(if (id in cur) cur - id else cur + id, p); reload()
    }
    fun test() = run { val m = _ui.value.selected.firstOrNull() ?: return@run; val r = repo.testModel(m, p); _ui.update { it.copy(test = r) } }
    fun setAllowed(on: Boolean) = run { repo.setByokAllowed(on) }
}

/** Provider choice for every AI user, plus OpenRouter with their own key. */
@Composable
fun ProviderSection(vm: ByokViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val allowed by vm.allowed.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val sp = MediNestTheme.spacing
    if (vm.canUse) GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
            SectionHeading(stringResource(R.string.ai_provider_title))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(ui.active == AiProviders.CLINIC_GATEWAY, { vm.select(AiProviders.CLINIC_GATEWAY) }, { Text(stringResource(R.string.ai_provider_gateway)) })
                PROVIDERS.forEach { (id, label) -> FilterChip(ui.active == id, { vm.select(id) }, { Text(stringResource(label)) }, enabled = allowed) }
            }
            Text(stringResource(R.string.ai_provider_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            if (!allowed) StatusChip(stringResource(R.string.byok_disabled_by_admin), ClinicalStatus.Info)
            if (vm.canConfigure) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.byok_allow), Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                Switch(allowed, vm::setAllowed)
            }
            ui.error?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }

            if (allowed && ui.active in AiProviders.BYOK) {
                SectionHeading(stringResource(R.string.byok_title_for, stringResource(PROVIDERS.toMap().getValue(ui.active))))
                Text(stringResource(R.string.byok_explain), style = MediNestTheme.typography.bodySmall)
                if (ui.active == AiProviders.CUSTOM) {
                    var url by remember(ui.endpoint) { mutableStateOf(ui.endpoint.orEmpty()) }
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.byok_endpoint)) })
                    Text(stringResource(R.string.byok_endpoint_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    MediNestButton(stringResource(R.string.save), { vm.saveEndpoint(url) }, kind = ButtonKind.Secondary, enabled = url.isNotBlank() && !ui.busy)
                }
                if (ui.maskedKey.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.byok_saved_key, ui.maskedKey), Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                    TextButton(onClick = vm::validate, enabled = !ui.busy) { Text(stringResource(R.string.byok_validate)) }
                    TextButton(onClick = vm::deleteKey, enabled = !ui.busy) { Text(stringResource(R.string.remove)) }
                }
                PasswordField(stringResource(if (ui.maskedKey.isEmpty()) R.string.byok_key_generic else R.string.byok_replace_key), key, { key = it })
                MediNestButton(stringResource(R.string.byok_save_key), { vm.saveKey(key); key = "" }, enabled = key.isNotBlank() && !ui.busy)
                ui.check?.let { c ->
                    StatusChip(c.message, if (c.ok) ClinicalStatus.Healthy else ClinicalStatus.Critical)
                    c.usage.forEach { (k, v) -> Text("$k: $v", style = MediNestTheme.typography.labelSmall) }
                }

                if (ui.maskedKey.isNotEmpty()) {
                    SectionHeading(stringResource(R.string.byok_models))
                    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        MediNestButton(stringResource(R.string.byok_load_models), { vm.loadModels(false) }, kind = ButtonKind.Secondary, enabled = !ui.busy)
                        TextButton(onClick = { vm.loadModels(true) }, enabled = !ui.busy) { Text(stringResource(R.string.byok_refresh)) }
                    }
                    if (ui.selected.isNotEmpty()) Text(stringResource(R.string.byok_selected, ui.selected.joinToString(" → ")), style = MediNestTheme.typography.bodySmall)
                    if (ui.models.isNotEmpty()) {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.byok_search)) })
                        ui.models.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }.take(40).forEach { m -> ModelRow(m, m.id in ui.selected) { vm.toggleModel(m.id) } }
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

private val PROVIDERS = listOf(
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
