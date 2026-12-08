package com.medinest.professional.core.designsystem.component

import androidx.compose.ui.draw.shadow

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

private val Pill = RoundedCornerShape(50)

/** [Ai] is the Rose-to-Ocean pill reserved for MediNest Assist actions. */
enum class ButtonKind { Primary, Secondary, Critical, Ai }

/** Pill buttons from the reference design: teal gradient primary, outlined secondary, coral critical. */
@Composable
fun MediNestButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val c = MediNestTheme.colors
    val scheme = MediNestTheme.scheme
    val (bg, fg) = when {
        !enabled -> Modifier.background(scheme.surfaceVariant, Pill) to scheme.onSurfaceVariant
        kind == ButtonKind.Primary -> Modifier.background(Brush.horizontalGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary), Pill) to Color.White
        kind == ButtonKind.Ai -> Modifier.background(Brush.horizontalGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Accent), Pill) to Color.White
        kind == ButtonKind.Secondary -> Modifier.border(1.5.dp, scheme.secondary, Pill) to scheme.secondary
        else -> Modifier.background(scheme.tertiary.copy(alpha = 0.18f), Pill) to c.critical
    }
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier
            .defaultMinSize(minHeight = MediNestTheme.spacing.minTouchTarget)
            .pressScale(interaction)
            .clip(Pill)
            .then(bg)
            .then(if (enabled && (kind == ButtonKind.Primary || kind == ButtonKind.Ai)) Modifier.shimmerSweep() else Modifier)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, style = MediNestTheme.typography.labelLarge, color = fg)
    }
}

enum class ClinicalStatus { Healthy, FollowUp, Critical, Info }

/** Status chip: color is always paired with an icon and text (never color alone). */
@Composable
fun StatusChip(label: String, status: ClinicalStatus, modifier: Modifier = Modifier) {
    val c = MediNestTheme.colors
    val (fg, bg, icon) = when (status) {
        ClinicalStatus.Healthy -> Triple(c.success, c.successContainer, Icons.Filled.CheckCircle)
        ClinicalStatus.FollowUp -> Triple(c.warning, c.warningContainer, Icons.Filled.Info)
        ClinicalStatus.Critical -> Triple(c.critical, c.criticalContainer, Icons.Filled.Warning)
        ClinicalStatus.Info -> Triple(c.info, c.infoContainer, Icons.Filled.Info)
    }
    Row(
        modifier.background(bg, Pill).border(1.dp, fg.copy(alpha = 0.35f), Pill).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Text(label, style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurface)
    }
}

/** Small rounded icon tile used on stat cards and quick actions. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Int = 36) {
    Box(
        modifier.size(size.dp).background(tint.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.55f).dp)) }
}

/**
 * Statistic card from the reference: icon badge, large value, caption.
 * [value] must come from application calculations on local records; pass null when unavailable.
 */
@Composable
fun StatCard(label: String, value: String?, icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    NeuCard(modifier) {
        // Centred, as in the design: a solid coloured disc with a white glyph, the counted value, then the caption.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(38.dp).shadow(8.dp, CircleShape, ambientColor = tint, spotColor = tint).background(tint, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            AnimatedCount(value, MediNestTheme.clinicalType.medicalValue, Modifier.padding(top = 8.dp), MediNestTheme.scheme.onSurface)
            Text(label, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Accent-tinted glass sheet for the one headline block of a screen (e.g. "Today's appointments"). */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = MediNestTheme.colors
    val shape = MediNestTheme.shapes.large
    Column(
        modifier
            .shadow(16.dp, shape, ambientColor = c.heroEnd, spotColor = c.heroEnd)
            .clip(shape)
            .background(Brush.linearGradient(listOf(c.heroStart, c.heroEnd)))
            // Two soft light discs in the corner, as on the design's hero cards.
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.10f), radius = size.height * 0.95f, center = androidx.compose.ui.geometry.Offset(size.width * 1.02f, size.height * 1.15f))
                drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.55f, center = androidx.compose.ui.geometry.Offset(size.width * 0.86f, -size.height * 0.1f))
            }
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.Transparent), endY = 260f))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.06f))), shape)
            .padding(20.dp),
        content = content,
    )
}

@Composable
fun QuickAction(label: String, icon: ImageVector, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        modifier
            .pressScale(interaction)
            .glass(MediNestTheme.shapes.medium)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(tint.copy(alpha = 0.16f), CircleShape).border(1.dp, tint.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(label, style = MediNestTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MediNestTheme.scheme.onSurface)
    }
}
