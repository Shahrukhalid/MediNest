package com.medinest.professional.feature.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.medinest.professional.core.designsystem.component.FilterChip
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
import com.medinest.professional.core.data.CopilotRepository
import com.medinest.professional.core.data.CopilotSettings
import com.medinest.professional.core.designsystem.component.AiOrb
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.OrbState
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CopilotSettingsViewModel @Inject constructor(private val copilot: CopilotRepository, sessions: SessionManager) : ViewModel() {
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val settings: StateFlow<CopilotSettings> = copilot.settings.stateIn(viewModelScope, SharingStarted.Eagerly, CopilotSettings())
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun save(auto: Boolean, daily: Boolean, hour: Int) = viewModelScope.launch {
        _error.value = try { copilot.save(auto, daily, hour); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError().message }
    }
}

/** AI Copilot: reads every new report and sends a morning digest. Results are drafts until a clinician approves them. */
@Composable
fun CopilotSettingsSection(vm: CopilotSettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    GlassPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AiOrb(if (s.autoAnalyze || s.dailyReport) OrbState.Idle else OrbState.Off, size = 44.dp)
            SectionHeading(stringResource(R.string.copilot_title), Modifier.padding(start = 12.dp))
        }
        Text(stringResource(R.string.copilot_explain), style = MediNestTheme.typography.bodySmall)
        Toggle(stringResource(R.string.copilot_auto), stringResource(R.string.copilot_auto_hint), s.autoAnalyze, vm.canConfigure) { vm.save(it, s.dailyReport, s.dailyHour) }
        Toggle(stringResource(R.string.copilot_daily), stringResource(R.string.copilot_daily_hint), s.dailyReport, vm.canConfigure) { vm.save(s.autoAnalyze, it, s.dailyHour) }
        if (s.dailyReport) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(6, 7, 8, 9, 18, 21).forEach { h -> FilterChip(s.dailyHour == h, { vm.save(s.autoAnalyze, s.dailyReport, h) }, { Text("%02d:00".format(h)) }, enabled = vm.canConfigure) }
        }
        Text(stringResource(R.string.copilot_privacy), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        error?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }
    }
}

@Composable
private fun Toggle(title: String, hint: String, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MediNestTheme.typography.titleSmall)
            Text(hint, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
        Switch(on, onChange, enabled = enabled)
    }
}
