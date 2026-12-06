package com.medinest.professional.feature.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.ByokRepository
import com.medinest.professional.core.database.entity.ProviderUsageRow
import com.medinest.professional.core.designsystem.component.AiOrb
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.OrbState
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HubUi(
    val active: String = AiProviders.CLINIC_GATEWAY,
    val providers: List<ByokRepository.ProviderSummary> = emptyList(),
    val usage: List<ProviderUsageRow> = emptyList(),
    val loaded: Boolean = false,
)

@HiltViewModel
class AiHubViewModel @Inject constructor(private val repo: ByokRepository, sessions: SessionManager) : ViewModel() {
    val canUse = sessions.current()?.has(Permission.USE_AI) == true
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val allowed: StateFlow<Boolean> = repo.byokAllowed.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    private val _ui = MutableStateFlow(HubUi())
    val ui: StateFlow<HubUi> = _ui.asStateFlow()

    fun refresh() {
        if (!canUse) return
        viewModelScope.launch {
            _ui.value = HubUi(
                runCatching { repo.activeProviderId() }.getOrDefault(AiProviders.CLINIC_GATEWAY),
                runCatching { repo.providers() }.getOrDefault(emptyList()),
                runCatching { repo.usage(30) }.getOrDefault(emptyList()),
                true,
            )
        }
    }

    fun setAllowed(on: Boolean) = viewModelScope.launch { runCatching { repo.setByokAllowed(on) }; refresh() }
}

/** AI settings home: active provider, every provider's status, offline AI status, usage, privacy and admin policy. */
@Composable
fun AiHubScreen(openProvider: (String) -> Unit, openOffline: () -> Unit = {}, vm: AiHubViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val allowed by vm.allowed.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.ai_settings), style = MediNestTheme.clinicalType.pageTitle)
        if (!vm.canUse && vm.canConfigure) NeuCard(Modifier.fillMaxWidth(), onClick = { openProvider(AiProviders.CLINIC_GATEWAY) }) {
            Text(stringResource(R.string.ai_gateway_admin), style = MediNestTheme.typography.titleMedium)
        }
        if (vm.canUse) {
            val active = ui.providers.firstOrNull { it.id == ui.active }
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AiOrb(if (active?.configured == true && active.enabled) OrbState.Idle else OrbState.Off, size = 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ai_active_provider), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                        Text(active?.name ?: "—", style = MediNestTheme.typography.titleMedium)
                        active?.models?.firstOrNull()?.let { Text(stringResource(R.string.ai_active_model, it), style = MediNestTheme.typography.bodySmall) }
                    }
                }
            }

            SectionHeading(stringResource(R.string.ai_providers))
            Text(stringResource(R.string.ai_provider_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            ui.providers.sortedBy { if (it.id == AiProviders.CLINIC_GATEWAY) 0 else 1 }.forEach { p ->
                NeuCard(Modifier.fillMaxWidth(), onClick = { openProvider(p.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MediNestTheme.typography.titleSmall)
                            Text(stringResource(if (p.sendsDataOffDevice) R.string.ai_online else R.string.ai_on_device) +
                                (p.models.firstOrNull()?.let { " · $it" } ?: ""), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        when {
                            p.id == ui.active && p.configured && p.enabled -> StatusChip(stringResource(R.string.byok_in_use), ClinicalStatus.Healthy)
                            !p.enabled && p.id != AiProviders.CLINIC_GATEWAY && !allowed -> StatusChip(stringResource(R.string.ai_status_off_admin), ClinicalStatus.Info)
                            !p.enabled -> StatusChip(stringResource(R.string.ai_status_off), ClinicalStatus.Info)
                            p.configured -> StatusChip(stringResource(R.string.ai_status_ready), ClinicalStatus.Healthy)
                            else -> StatusChip(stringResource(R.string.ai_status_setup), ClinicalStatus.FollowUp)
                        }
                    }
                }
            }

            // Offline AI: model installation is available; on-device inference arrives with the LiteRT-LM runtime step.
            NeuCard(Modifier.fillMaxWidth(), onClick = openOffline) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ai_offline_title), style = MediNestTheme.typography.titleSmall)
                        Text(stringResource(R.string.ai_offline_body), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                    StatusChip(stringResource(R.string.ai_offline_manage), ClinicalStatus.Info)
                }
            }

            SectionHeading(stringResource(R.string.ai_usage_title))
            if (ui.loaded && ui.usage.isEmpty()) Text(stringResource(R.string.ai_usage_none), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            ui.usage.forEach { u ->
                val name = ui.providers.firstOrNull { it.id == u.provider }?.name ?: u.provider
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(name, Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                    Text(stringResource(R.string.ai_usage_row, u.answers, u.promptTokens + u.completionTokens) + (u.cost?.let { " · %.4f".format(it) } ?: ""),
                        style = MediNestTheme.typography.bodySmall)
                }
            }
            Text(stringResource(R.string.ai_usage_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)

            SectionHeading(stringResource(R.string.ai_privacy_title))
            GlassPanel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ai_privacy_points), style = MediNestTheme.typography.bodySmall)
            }
        }

        if (vm.canConfigure) {
            SectionHeading(stringResource(R.string.ai_admin_title))
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.byok_allow), Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                    Switch(allowed, { vm.setAllowed(it) })
                }
            }
            NeuCard(Modifier.fillMaxWidth(), onClick = { openProvider(AiProviders.CLINIC_GATEWAY) }) {
                Text(stringResource(R.string.ai_gateway_and_copilot), style = MediNestTheme.typography.titleSmall)
                Text(stringResource(R.string.ai_gateway_and_copilot_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
    }
}
