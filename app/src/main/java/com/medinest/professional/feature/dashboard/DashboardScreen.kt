package com.medinest.professional.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatTile
import com.medinest.professional.core.designsystem.theme.MediNestTheme

@Composable
fun DashboardScreen(viewModel: DashboardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DashboardContent(state)
}

@Composable
internal fun DashboardContent(state: DashboardUiState) {
    val s = MediNestTheme.spacing
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.screenPadding),
        verticalArrangement = Arrangement.spacedBy(s.lg),
    ) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.app_full_name), style = MediNestTheme.typography.displaySmall)
            Text(
                stringResource(R.string.tagline),
                style = MediNestTheme.clinicalType.supporting,
                color = MediNestTheme.scheme.onSurfaceVariant,
            )
        }
        when (state) {
            DashboardUiState.Loading -> repeat(2) { SkeletonBlock() }
            is DashboardUiState.Error -> ErrorState(state.message)
            is DashboardUiState.Ready -> {
                StatTile(stringResource(R.string.audit_entries), state.auditEntryCount.toString(), Modifier.fillMaxWidth())
                EmptyState(
                    title = stringResource(R.string.dashboard_empty_title),
                    body = stringResource(R.string.dashboard_empty_body),
                )
            }
        }
    }
}
