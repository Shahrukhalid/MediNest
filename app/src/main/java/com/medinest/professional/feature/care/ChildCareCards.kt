package com.medinest.professional.feature.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * Offline cards for parents of young children. Content follows WHO Integrated Management of Childhood Illness
 * (IMCI): the general danger signs, the signs of severe dehydration, and home ORS amounts after each loose stool.
 * No medicine doses are given here: the medicine's label or a pharmacist decides those.
 */
@Composable
fun ChildCareScreen(openNearby: () -> Unit) {
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.child_care_title), style = MediNestTheme.typography.headlineSmall)
        Card(stringResource(R.string.child_danger_title), stringArrayResource(R.array.child_danger_signs).toList(), urgent = true)
        MediNestButton(stringResource(R.string.child_nearest_hospital), openNearby, Modifier.fillMaxWidth(), kind = ButtonKind.Critical, icon = Icons.Filled.LocationOn)
        Card(stringResource(R.string.child_diarrhoea_title), stringArrayResource(R.array.child_diarrhoea).toList())
        Card(stringResource(R.string.child_dehydration_title), stringArrayResource(R.array.child_dehydration).toList(), urgent = true)
        Card(stringResource(R.string.child_fever_title), stringArrayResource(R.array.child_fever).toList())
        Text(stringResource(R.string.child_care_source), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
}

@Composable
private fun Card(title: String, lines: List<String>, urgent: Boolean = false) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Text(title, style = MediNestTheme.clinicalType.sectionHeading, color = if (urgent) MediNestTheme.colors.critical else Color.Unspecified)
        lines.forEach { Text("• $it", style = MediNestTheme.typography.bodyMedium) }
    }
}
