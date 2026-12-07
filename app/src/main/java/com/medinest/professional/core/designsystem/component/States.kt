package com.medinest.professional.core.designsystem.component

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.Info,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(MediNestTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md),
    ) {
        // Glass medallion with a gradient ring that floats gently (still with reduced motion).
        val float = if (MediNestTheme.reducedMotion) 0f else {
            val t = rememberInfiniteTransition(label = "emptyFloat")
            val v by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "y")
            v
        }
        Icon(
            icon, contentDescription = null,
            tint = MediNestTheme.scheme.primary,
            modifier = Modifier
                .graphicsLayer { translationY = float * density }
                .size(80.dp)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary.map { it.copy(alpha = 0.22f) }), CircleShape)
                .border(1.5.dp, androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary), CircleShape)
                .padding(20.dp),
        )
        Text(title, style = MediNestTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, style = MediNestTheme.clinicalType.supporting, color = MediNestTheme.scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val c = MediNestTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(c.criticalContainer, MediNestTheme.shapes.medium)
            .border(1.dp, c.critical.copy(alpha = 0.4f), MediNestTheme.shapes.medium)
            .padding(MediNestTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            Icon(Icons.Filled.Warning, contentDescription = "Error", tint = c.critical)
            Text(message, style = MediNestTheme.typography.bodyMedium)
        }
        if (onRetry != null) BrutalButton("Retry", onRetry)
    }
}

/** Shimmer placeholder for loading lists. Static when reduced motion is on. */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier) {
    val a = if (MediNestTheme.reducedMotion) 0.6f else {
        val t = rememberInfiniteTransition(label = "skeleton")
        val v by t.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
        v
    }
    Spacer(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .alpha(a)
            .glass(MediNestTheme.shapes.medium)
            .shimmerSweep()
            .semantics { contentDescription = "Loading" },
    )
}

/** Tile showing one statistic computed by application code from local records. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    NeuCard(modifier) {
        Text(label.uppercase(), style = MediNestTheme.clinicalType.fieldLabel, color = MediNestTheme.scheme.onSurfaceVariant)
        Spacer(Modifier.height(MediNestTheme.spacing.sm))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MediNestTheme.clinicalType.medicalValue, color = MediNestTheme.scheme.onSurface)
            if (unit != null) {
                Text(" $unit", style = MediNestTheme.clinicalType.medicalUnit, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
    }
}

/** Marks AI-produced content so it is never confused with clinician-confirmed records (spec Part 13). */
@Composable
fun AiGeneratedBadge(modifier: Modifier = Modifier) {
    val c = MediNestTheme.colors
    Text(
        "AI DRAFT · NOT CLINICIAN-CONFIRMED",
        style = MediNestTheme.typography.labelSmall,
        color = c.aiGenerated,
        modifier = modifier
            .background(c.aiGeneratedContainer, MediNestTheme.shapes.extraSmall)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MediNestTheme.clinicalType.sectionHeading, modifier = modifier.padding(vertical = MediNestTheme.spacing.sm))
}
