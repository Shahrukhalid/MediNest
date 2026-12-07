package com.medinest.professional.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.CopilotRepository
import com.medinest.professional.core.data.CopilotStatus
import com.medinest.professional.core.designsystem.component.AiOrb
import com.medinest.professional.core.designsystem.component.OrbState
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.designsystem.component.glass
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class CopilotCardViewModel @Inject constructor(copilot: CopilotRepository, sessions: SessionManager) : ViewModel() {
    val visible = sessions.current()?.let { it.has(Permission.USE_AI) || it.has(Permission.CONFIGURE_AI) } == true
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val status: StateFlow<CopilotStatus?> = copilot.observeStatus().map<CopilotStatus, CopilotStatus?> { it }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** The "alive" AI presence on the dashboard: what the copilot did in the last day, from stored records only. */
@Composable
fun CopilotCard(openAssistant: () -> Unit, openSettings: () -> Unit, vm: CopilotCardViewModel = hiltViewModel()) {
    val st by vm.status.collectAsStateWithLifecycle()
    val s = st
    if (vm.visible && s != null) CopilotCardContent(s, vm.canConfigure, openAssistant, openSettings)
}

@Composable
private fun CopilotCardContent(s: CopilotStatus, canConfigure: Boolean, openAssistant: () -> Unit, openSettings: () -> Unit) {
    val on = s.settings.autoAnalyze || s.settings.dailyReport
    val c = MediNestTheme.colors
    Column(
        Modifier.fillMaxWidth().glass(MediNestTheme.shapes.large, elevated = true).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AiOrb(if (on) OrbState.Idle else OrbState.Off, size = 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.copilot_title), color = MediNestTheme.scheme.onSurface, style = MediNestTheme.typography.titleMedium)
                Text(
                    if (on) stringResource(R.string.copilot_status_on, s.analyzed24h, s.draftsPending) else stringResource(R.string.copilot_status_off),
                    color = MediNestTheme.scheme.onSurfaceVariant, style = MediNestTheme.typography.bodySmall,
                )
                if (s.settings.dailyReport) Text(stringResource(R.string.copilot_daily_at, "%02d:00".format(s.settings.dailyHour)), color = MediNestTheme.scheme.primary, style = MediNestTheme.typography.labelMedium)
            }
        }
        Row {
            TextButton(onClick = openAssistant) { Text(stringResource(R.string.copilot_open), color = MediNestTheme.scheme.primary) }
            if (canConfigure) TextButton(onClick = openSettings) { Text(stringResource(R.string.copilot_settings), color = MediNestTheme.scheme.onSurfaceVariant) }
        }
    }
}
