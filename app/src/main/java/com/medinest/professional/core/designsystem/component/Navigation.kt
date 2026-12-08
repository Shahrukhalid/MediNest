package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Close
import kotlinx.coroutines.launch
import androidx.compose.animation.core.snap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

data class TabItem(val label: String, val icon: ImageVector)

private val Bouncy = spring<androidx.compose.ui.unit.Dp>(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)

/**
 * Floating glass tab bar with a liquid selection pill. The pill's leading edge springs ahead and its trailing edge
 * follows, so it stretches toward the new tab and settles back; the selected icon turns white, lifts and bounces,
 * and a light haptic tick confirms the change. Reduced motion: the pill jumps and nothing bounces.
 */
@Composable
fun GlassTabBar(items: List<TabItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val shape = RoundedCornerShape(32.dp)
    val glow = MediNestTheme.scheme.primary
    var previous by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(selected) }
    val forward = selected >= previous
    LaunchedEffect(selected) { previous = selected }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(68.dp)
            .shadow(24.dp, shape, ambientColor = glow.copy(alpha = 0.35f), spotColor = glow.copy(alpha = 0.35f))
            .glass(shape, elevated = true)
            .padding(6.dp),
    ) {
        val slot = maxWidth / items.size
        val sel = selected.coerceAtLeast(0)
        fun edge(fast: Boolean) = if (reduced) snap<androidx.compose.ui.unit.Dp>() else
            spring<androidx.compose.ui.unit.Dp>(if (fast) 0.72f else 0.85f, if (fast) Spring.StiffnessMedium else Spring.StiffnessLow)
        val left by animateDpAsState(slot * sel, edge(fast = !forward), label = "pillL")
        val right by animateDpAsState(slot * (sel + 1), edge(fast = forward), label = "pillR")
        if (selected >= 0) Box(
            Modifier.offset(x = left + 2.dp).width((right - left - 4.dp).coerceAtLeast(0.dp)).fillMaxHeight()
                .shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = glow, spotColor = glow)
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.05f))), RoundedCornerShape(26.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val tint by animateColorAsState(
                    if (on) Color.White else MediNestTheme.scheme.onSurfaceVariant,
                    if (reduced) tween(0) else tween(220),
                    label = "tabTint",
                )
                val scale by animateFloatAsState(if (on && !reduced) 1.15f else 1f, if (reduced) tween(0) else spring(0.45f, Spring.StiffnessMediumLow), label = "tabScale")
                val lift by animateDpAsState(if (on && !reduced) (-2).dp else 0.dp, if (reduced) snap() else spring(0.5f, Spring.StiffnessMediumLow), label = "tabLift")
                val interaction = androidx.compose.runtime.remember { MutableInteractionSource() }
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .pressScale(interaction)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable(interaction, indication = null, role = Role.Tab) {
                            if (i != selected) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            onSelect(i)
                        }
                        .semantics { this.selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, tint = tint, modifier = Modifier.offset(y = lift).size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale })
                    Text(item.label, color = tint, style = MediNestTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.offset(y = lift))
                }
            }
        }
    }
}

data class SpeedDialAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** Dimmed layer behind an open menu; tapping it closes the menu. */
@Composable
fun MenuScrim(visible: Boolean, onDismiss: () -> Unit) {
    val reduced = MediNestTheme.reducedMotion
    AnimatedVisibility(visible, enter = fadeIn(tween(if (reduced) 0 else 220)), exit = fadeOut(tween(if (reduced) 0 else 180))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (MediNestTheme.isDark) 0.45f else 0.22f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close menu", onClick = onDismiss),
        )
    }
}

/**
 * Create button that opens a small menu of actions. The + turns into an ×, and the actions rise one after another
 * on a spring (nearest first). Each action is a glass chip with a tinted icon.
 */
@Composable
fun SpeedDial(open: Boolean, onToggle: () -> Unit, actions: List<SpeedDialAction>, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val turn by animateFloatAsState(if (open) 45f else 0f, if (reduced) tween(0) else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "fabTurn")
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEachIndexed { i, a ->
            val delay = (actions.size - 1 - i) * 45
            AnimatedVisibility(
                open,
                enter = if (reduced) fadeIn(tween(0)) else
                    fadeIn(tween(200, delay)) + slideInVertically(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium)) { it / 2 } + scaleIn(tween(260, delay), initialScale = 0.85f),
                exit = if (reduced) fadeOut(tween(0)) else fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f) + slideOutVertically(tween(150)) { it / 3 },
            ) {
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier.pressScale(interaction).glass(RoundedCornerShape(18.dp), elevated = true)
                        .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button) { a.onClick() }
                        .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(32.dp).background(MediNestTheme.scheme.primary.copy(alpha = 0.14f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Icon(a.icon, null, tint = MediNestTheme.scheme.primary, modifier = Modifier.size(18.dp))
                    }
                    Text(a.label, style = MediNestTheme.typography.labelLarge, color = MediNestTheme.scheme.onSurface)
                }
            }
        }
        val interaction = remember { MutableInteractionSource() }
        val primary = MediNestTheme.scheme.primary
        Box(
            Modifier.size(60.dp).pressScale(interaction)
                .shadow(14.dp, CircleShape, ambientColor = primary, spotColor = primary)
                .clip(CircleShape)
                .background(primary)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)))
                .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = if (open) "Close create menu" else "Create" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, null, tint = MediNestTheme.scheme.onPrimary, modifier = Modifier.size(28.dp).rotate(turn))
        }
    }
}

data class GlassMenuItem(val label: String, val icon: ImageVector, val onClick: () -> Unit, val destructive: Boolean = false)

/** Compact overflow menu (⋯) on a glass sheet; Material's menu animation scales it in from its anchor. */
@Composable
fun GlassMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<GlassMenuItem>) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = MediNestTheme.scheme.surface.copy(alpha = 0.96f),
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
    ) {
        items.forEach { m ->
            val color = if (m.destructive) MediNestTheme.scheme.error else MediNestTheme.scheme.onSurface
            DropdownMenuItem(
                text = { Text(m.label, color = color, style = MediNestTheme.typography.bodyMedium) },
                leadingIcon = { Icon(m.icon, null, tint = color) },
                onClick = { onDismiss(); m.onClick() },
            )
        }
    }
}

/**
 * Entrance for a screen's sections: each fades in and rises 16 dp, [index] × 60 ms after the previous one.
 * Runs once per composition of the screen; nothing moves with reduced motion.
 */
@Composable
fun Modifier.staggeredEnter(index: Int): Modifier {
    if (MediNestTheme.reducedMotion) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(index * 60L); p.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow)) }
    return this.graphicsLayer { alpha = p.value; translationY = (1f - p.value) * 16.dp.toPx() }
}

data class AssistPrompt(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * The floating assistant ("MediNest Assist"), available on every screen.
 * - Tap: the orb morphs open into a small panel of suggestions for the current screen (patient-specific on a
 *   patient's page); tap again or outside to close.
 * - Drag: move it anywhere; on release it springs to the nearest side, inside the safe area.
 * - First appearance: its name slides out beside the orb for a moment, then tucks away.
 * All motion is skipped with reduced motion. It is an assistant for clinicians, not a doctor, and says so.
 */
@Composable
fun AssistBubble(
    name: String,
    disclaimer: String,
    prompts: List<AssistPrompt>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    bottomInset: androidx.compose.ui.unit.Dp,
) {
    val reduced = MediNestTheme.reducedMotion
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bubble = 56.dp
        val margin = 16.dp
        val maxX = with(density) { (maxWidth - bubble - margin * 2).toPx() }
        val maxY = with(density) { (maxHeight - bubble - bottomInset - margin * 2).toPx() }
        val x = remember { Animatable(0f) }
        val y = remember { Animatable(0f) } // 0 = resting spot above the dock; negative = higher
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val onRight = x.value > maxX / 2
        var peek by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(!reduced) }
        LaunchedEffect(Unit) { if (peek) { kotlinx.coroutines.delay(2600); peek = false } }

        MenuScrim(expanded) { onExpandedChange(false) }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = margin, bottom = bottomInset + margin)
                .offset { androidx.compose.ui.unit.IntOffset(x.value.toInt(), y.value.toInt()) }
                .then(if (expanded) Modifier.width(280.dp) else Modifier)
                .offset(x = if (expanded && onRight) bubble - 280.dp else 0.dp),
            horizontalAlignment = if (onRight) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                expanded,
                enter = if (reduced) fadeIn(tween(0)) else fadeIn(tween(180)) + scaleIn(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium), initialScale = 0.6f,
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (onRight) 1f else 0f, 1f)),
                exit = if (reduced) fadeOut(tween(0)) else fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.7f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (onRight) 1f else 0f, 1f)),
            ) {
                Column(
                    // Nearly opaque: a translucent panel let the screen behind read through the suggestions.
                    Modifier.fillMaxWidth()
                        .shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = MediNestTheme.colors.glassShadow, spotColor = MediNestTheme.colors.glassShadow)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MediNestTheme.scheme.surface.copy(alpha = 0.97f))
                        .border(1.dp, MediNestTheme.scheme.primary.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AiOrb(OrbState.Idle, size = 30.dp)
                        Text(name, style = MediNestTheme.typography.titleSmall, color = MediNestTheme.scheme.onSurface)
                    }
                    Text(disclaimer, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    prompts.forEachIndexed { i, p ->
                        val shown = remember { Animatable(if (reduced) 1f else 0f) }
                        LaunchedEffect(Unit) { if (!reduced) { kotlinx.coroutines.delay(60L + i * 55L); shown.animateTo(1f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) } }
                        Row(
                            Modifier.fillMaxWidth()
                                .graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 14.dp.toPx() }
                                .clip(RoundedCornerShape(14.dp))
                                .background(MediNestTheme.scheme.primary.copy(alpha = 0.08f))
                                .clickable(role = Role.Button) { onExpandedChange(false); p.onClick() }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(p.icon, null, tint = MediNestTheme.scheme.primary, modifier = Modifier.size(18.dp))
                            Text(p.label, style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.onSurface)
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onRight) PeekLabel(name, peek && !expanded)
                val interaction = remember { MutableInteractionSource() }
                val c = MediNestTheme.colors
                val glow by androidx.compose.animation.core.rememberInfiniteTransition(label = "assistGlow")
                    .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(2400), androidx.compose.animation.core.RepeatMode.Reverse), label = "glow")
                val ring = if (reduced || expanded) 0f else glow
                Box(
                    Modifier.size(bubble)
                        .pointerInput(maxX, maxY) {
                            detectDragGestures(
                                onDragStart = { onExpandedChange(false); peek = false },
                                onDragEnd = {
                                    scope.launch { x.animateTo(if (x.value > maxX / 2) maxX else 0f, if (reduced) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
                                },
                            ) { change, drag ->
                                change.consume()
                                scope.launch {
                                    x.snapTo((x.value + drag.x).coerceIn(0f, maxX))
                                    y.snapTo((y.value + drag.y).coerceIn(-maxY, 0f))
                                }
                            }
                        }
                        .pressScale(interaction)
                        .drawBehind {
                            if (ring > 0f) drawCircle(c.heroStart.copy(alpha = 0.25f * (1f - ring)), radius = size.minDimension / 2 * (1f + 0.25f * ring))
                        }
                        .shadow(12.dp, CircleShape, ambientColor = c.glassShadow, spotColor = c.glassShadow)
                        .clip(CircleShape)
                        .background(MediNestTheme.scheme.surface.copy(alpha = 0.94f))
                        .border(1.dp, MediNestTheme.scheme.primary.copy(alpha = 0.35f), CircleShape)
                        .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button) { peek = false; onExpandedChange(!expanded) }
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.Crossfade(expanded, label = "assistIcon") { open ->
                        if (open) Icon(androidx.compose.material.icons.Icons.Filled.Close, null, tint = MediNestTheme.scheme.primary, modifier = Modifier.size(24.dp))
                        else AiOrb(OrbState.Working, size = 40.dp)
                    }
                }
                if (!onRight) PeekLabel(name, peek && !expanded)
            }
        }
    }
}

@Composable
private fun PeekLabel(text: String, visible: Boolean) {
    val reduced = MediNestTheme.reducedMotion
    AnimatedVisibility(
        visible,
        enter = if (reduced) fadeIn(tween(0)) else fadeIn() + androidx.compose.animation.expandHorizontally(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)),
        exit = if (reduced) fadeOut(tween(0)) else fadeOut() + androidx.compose.animation.shrinkHorizontally(),
    ) {
        Text(
            text,
            Modifier.glass(RoundedCornerShape(16.dp), elevated = true).padding(horizontal = 12.dp, vertical = 8.dp),
            style = MediNestTheme.typography.labelLarge, color = MediNestTheme.scheme.onSurface, maxLines = 1,
        )
    }
}
