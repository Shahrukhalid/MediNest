package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * Glass dialog with the same slots as Material's AlertDialog. It fades in and scales up from 0.92 (220 ms);
 * reduced motion shows it at once. The sheet is near-opaque so text stays readable over any screen.
 */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    Dialog(onDismissRequest) {
        val reduced = MediNestTheme.reducedMotion
        val p = remember { Animatable(if (reduced) 1f else 0f) }
        LaunchedEffect(Unit) { if (!reduced) p.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
        val shape = MediNestTheme.shapes.extraLarge
        val scheme = MediNestTheme.scheme
        Column(
            modifier
                .graphicsLayer { alpha = p.value; val s = 0.92f + 0.08f * p.value; scaleX = s; scaleY = s }
                .fillMaxWidth()
                .clip(shape)
                .background(scheme.surfaceContainerHigh.copy(alpha = 0.97f))
                .background(Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.08f), Color.Transparent)))
                .border(1.dp, Brush.linearGradient(BrandGradients.Primary.map { it.copy(alpha = 0.45f) }), shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) Box(Modifier.align(Alignment.CenterHorizontally)) {
                CompositionLocalProvider(LocalContentColor provides scheme.primary) { icon() }
            }
            if (title != null) ProvideTextStyle(MediNestTheme.typography.titleLarge) {
                CompositionLocalProvider(LocalContentColor provides scheme.onSurface) { title() }
            }
            if (text != null) Box(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                ProvideTextStyle(MediNestTheme.typography.bodyMedium) {
                    CompositionLocalProvider(LocalContentColor provides scheme.onSurfaceVariant) { text() }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/**
 * Glass filter chip with the same leading parameters as Material's FilterChip. Selected chips fill with the
 * Ocean-to-Mint gradient and show a check; the change animates with a small spring.
 */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val reduced = MediNestTheme.reducedMotion
    val on by animateFloatAsState(if (selected) 1f else 0f, if (reduced) tween(0) else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "chip")
    val interaction = remember { MutableInteractionSource() }
    val scheme = MediNestTheme.scheme
    val fg = if (selected) Color.White else scheme.onSurface
    Row(
        modifier
            .height(36.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .background(MediNestTheme.colors.glassFill)
            .background(Brush.horizontalGradient(BrandGradients.Primary.map { it.copy(alpha = on) }))
            .border(1.dp, if (selected) Color.White.copy(alpha = 0.35f) else scheme.outlineVariant, CircleShape)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            if (selected && leadingIcon == null) Icon(Icons.Filled.Check, null, Modifier.size((16 * on).dp))
            leadingIcon?.invoke()
            ProvideTextStyle(MediNestTheme.typography.labelLarge) { label() }
        }
    }
}

/**
 * Glass bottom sheet: dims the screen and slides up with a 250 ms spring; tap outside to close. Content scrolls.
 */
@Composable
fun GlassBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        val reduced = MediNestTheme.reducedMotion
        val p = remember { Animatable(if (reduced) 1f else 0f) }
        LaunchedEffect(Unit) { if (!reduced) p.animateTo(1f, spring(Spring.DampingRatioNoBouncy, 380f)) }
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f * p.value))
                .clickable(remember { MutableInteractionSource() }, null, onClick = onDismissRequest),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .graphicsLayer { translationY = (1f - p.value) * size.height }
                    .clip(shape)
                    .background(MediNestTheme.scheme.surfaceContainerHigh.copy(alpha = 0.98f))
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.3f), Color.Transparent)), shape)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).background(MediNestTheme.scheme.outline.copy(alpha = 0.5f), CircleShape))
                Box(Modifier.height(12.dp))
                content()
            }
        }
    }
}
