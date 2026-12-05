package com.medinest.professional.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/** Honest placeholder: states which roadmap phase delivers the module. No fake data. */
@Composable
fun PendingFeatureScreen(title: String, phase: Int) {
    Column(Modifier.fillMaxSize().padding(MediNestTheme.spacing.screenPadding)) {
        Text(title, style = MediNestTheme.clinicalType.pageTitle)
        GlassPanel(Modifier.padding(top = MediNestTheme.spacing.lg)) {
            EmptyState(
                title = stringResource(R.string.feature_pending_title),
                body = stringResource(R.string.feature_pending_body, phase),
            )
        }
    }
}
