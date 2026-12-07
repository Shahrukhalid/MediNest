package com.medinest.professional.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.shimmerSweep
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme

private const val WEBSITE = "https://nexonictechnologies.com/"
private const val EMAIL = "info@nexonictechnologies.com"
private const val NDM_PAGE = "https://nexonictechnologies.com/project/ndm/"
private const val NDM_DOWNLOAD = "https://github.com/nexonic-technologies/nexonic-download-manager/releases/latest"

/** "Made by Nexonic Technologies" block on the About screen: company, website, contact and the NDM app. */
@Composable
fun NexonicSection(modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    val sp = MediNestTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(sp.md)) {
        // Brand header: gradient mark, name and a light sweep.
        Column(
            Modifier.fillMaxWidth().staggeredEnter(0)
                .background(Brush.linearGradient(BrandGradients.Background), MediNestTheme.shapes.large)
                .background(Brush.linearGradient(BrandGradients.Primary.map { it.copy(alpha = 0.28f) }), MediNestTheme.shapes.large)
                .border(1.dp, Brush.linearGradient(BrandGradients.Primary.map { it.copy(alpha = 0.6f) }), MediNestTheme.shapes.large)
                .shimmerSweep()
                .padding(sp.lg),
            verticalArrangement = Arrangement.spacedBy(sp.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Box(Modifier.size(52.dp).background(Brush.linearGradient(BrandGradients.Primary), CircleShape), contentAlignment = Alignment.Center) {
                    Text("N", color = Color.White, style = MediNestTheme.typography.headlineSmall)
                }
                Column {
                    Text(stringResource(R.string.nexonic_made_by), style = MediNestTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                    Text(stringResource(R.string.nexonic_name), style = MediNestTheme.typography.titleLarge, color = Color.White)
                }
            }
            Text(stringResource(R.string.nexonic_about), style = MediNestTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            MediNestButton(stringResource(R.string.nexonic_visit), { uri.openUri(WEBSITE) }, Modifier.padding(top = sp.xs), icon = Icons.Filled.Home)
        }

        // Nexonic Download Manager
        NeuCard(Modifier.fillMaxWidth().staggeredEnter(1)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Box(Modifier.size(44.dp).background(Brush.linearGradient(BrandGradients.Accent), MediNestTheme.shapes.medium), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ndm_name), style = MediNestTheme.typography.titleMedium)
                    Text(stringResource(R.string.ndm_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(top = sp.sm), horizontalArrangement = Arrangement.spacedBy(sp.sm), verticalAlignment = Alignment.CenterVertically) {
                MediNestButton(stringResource(R.string.ndm_download), { uri.openUri(NDM_DOWNLOAD) }, kind = ButtonKind.Ai)
                TextButton(onClick = { uri.openUri(NDM_PAGE) }) { Text(stringResource(R.string.ndm_learn_more)) }
            }
        }

        // Contact
        GlassPanel(Modifier.fillMaxWidth().staggeredEnter(2)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Icon(Icons.Filled.Email, null, tint = MediNestTheme.scheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.nexonic_contact), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                    Text(EMAIL, style = MediNestTheme.typography.titleSmall)
                }
                TextButton(onClick = { uri.openUri("mailto:$EMAIL") }) { Text(stringResource(R.string.nexonic_email_us)) }
            }
            Text(stringResource(R.string.nexonic_copyright), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.padding(top = sp.sm))
        }
    }
}
