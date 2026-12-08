package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * Scrollable glass pill tabs. A gradient indicator slides and resizes to the selected tab (220 ms) and the row
 * scrolls the selected tab into view. Reduced motion: the indicator jumps.
 */
@Composable
fun GlassTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val bounds = remember { mutableStateMapOf<Int, Pair<Dp, Dp>>() }
    val target = bounds[selected]
    val spec: androidx.compose.animation.core.AnimationSpec<Dp> = if (reduced) tween(0) else androidx.compose.animation.core.spring(0.78f, androidx.compose.animation.core.Spring.StiffnessMediumLow)
    val x by animateDpAsState(target?.first ?: 0.dp, spec, label = "tabX")
    val w by animateDpAsState(target?.second ?: 0.dp, spec, label = "tabW")
    LaunchedEffect(selected, target) {
        val t = target ?: return@LaunchedEffect
        val px = with(density) { t.first.toPx() }.toInt()
        if (reduced) scroll.scrollTo((px - 48).coerceAtLeast(0)) else scroll.animateScrollTo((px - 48).coerceAtLeast(0))
    }
    val pill = CircleShape
    Box(modifier.fillMaxWidth().glass(pill, elevated = true).horizontalScroll(scroll).padding(4.dp)) {
        if (target != null) Box(
            Modifier.offset(x = x).width(w).height(40.dp)
                .background(Brush.horizontalGradient(BrandGradients.Primary), pill),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                Box(
                    Modifier.height(40.dp)
                        .onGloballyPositioned { c -> with(density) { bounds[i] = c.positionInParent().x.toDp() to c.size.width.toDp() } }
                        .clip(pill)
                        .clickable(role = Role.Tab) { onSelect(i) }
                        .semantics { this.selected = on }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, style = MediNestTheme.typography.labelLarge,
                        color = if (on) Color.White else MediNestTheme.scheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Tappable glass search pill that opens the full search screen. */
@Composable
fun GlassSearchBar(hint: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().height(52.dp)
            .pressScale(interaction)
            .glass(CircleShape)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Search, null, tint = MediNestTheme.scheme.primary)
        Text(hint, style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Small glass chip for times and dates on list rows. */
@Composable
fun TimeChip(text: String, modifier: Modifier = Modifier, tint: Color = MediNestTheme.scheme.primary) {
    Text(
        text, style = MediNestTheme.typography.labelSmall, color = tint, maxLines = 1,
        modifier = modifier.background(tint.copy(alpha = 0.12f), CircleShape).border(1.dp, tint.copy(alpha = 0.3f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Live status pill with a breathing dot, e.g. "Offline mode" for on-device AI. */
@Composable
fun LivePill(label: String, tint: Color, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val t = rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "dot")
    Row(
        modifier.background(tint.copy(alpha = 0.16f), CircleShape).border(1.dp, tint.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).background(tint.copy(alpha = if (reduced) 1f else a), CircleShape))
        Text(label, style = MediNestTheme.typography.labelMedium, color = tint)
    }
}

/** A soft light band that sweeps across a surface every few seconds. Off with reduced motion. */
@Composable
fun Modifier.shimmerSweep(): Modifier {
    if (MediNestTheme.reducedMotion) return this
    val t = rememberInfiniteTransition(label = "sweep")
    val p by t.animateFloat(-0.6f, 2.2f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "p")
    return drawWithContent {
        drawContent()
        if (p in -0.4f..1.4f) {
            val x = size.width * p
            drawRect(
                Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.18f), Color.Transparent),
                    start = Offset(x - size.width * 0.3f, 0f), end = Offset(x + size.width * 0.3f, size.height),
                ),
            )
        }
    }
}
