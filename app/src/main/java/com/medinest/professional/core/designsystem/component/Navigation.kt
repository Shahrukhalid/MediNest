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
 * Floating glass tab bar. A tinted pill slides under the selected tab with a soft spring and the icon gives a small
 * bounce. No movement with reduced motion.
 */
@Composable
fun GlassTabBar(items: List<TabItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val shape = RoundedCornerShape(30.dp)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .glass(shape, elevated = true)
            .padding(6.dp),
    ) {
        val slot = maxWidth / items.size
        val x by animateDpAsState(slot * selected.coerceAtLeast(0), if (reduced) spring(stiffness = Spring.StiffnessHigh) else Bouncy, label = "tabPill")
        if (selected >= 0) Box(
            Modifier.offset(x = x).width(slot).fillMaxHeight()
                .clip(RoundedCornerShape(24.dp))
                .background(MediNestTheme.scheme.primary.copy(alpha = 0.16f)),
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val tint by animateColorAsState(if (on) MediNestTheme.scheme.primary else MediNestTheme.scheme.onSurfaceVariant, label = "tabTint")
                val scale by animateFloatAsState(if (on && !reduced) 1.12f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "tabScale")
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(role = Role.Tab) { onSelect(i) }
                        .semantics { this.selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, null, tint = tint, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = scale; scaleY = scale })
                    Text(item.label, color = tint, style = MediNestTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

data class SpeedDialAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** Dimmed layer behind an open menu; tapping it closes the menu. */
@Composable
fun MenuScrim(visible: Boolean, onDismiss: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) {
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
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f) + slideOutVertically(tween(150)) { it / 3 },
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

/**
 * "Doctor AI": a small floating orb available on every screen. Tapping it opens the assistant, about the patient on
 * screen when there is one. Nearly opaque so content scrolling behind it never shows through; the orb pulses slowly.
 */
@Composable
fun DoctorAiBubble(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val c = MediNestTheme.colors
    Box(
        modifier.size(56.dp).pressScale(interaction)
            .shadow(12.dp, CircleShape, ambientColor = c.glassShadow, spotColor = c.glassShadow)
            .clip(CircleShape)
            .background(MediNestTheme.scheme.surface.copy(alpha = 0.94f))
            .border(1.dp, MediNestTheme.scheme.primary.copy(alpha = 0.35f), CircleShape)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { AiOrb(OrbState.Working, size = 40.dp) }
}
