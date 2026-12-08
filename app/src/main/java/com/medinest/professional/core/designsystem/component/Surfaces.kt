package com.medinest.professional.core.designsystem.component

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * MediNest uses one surface language: glass. Every card, panel, tile and bar is a translucent sheet with a hairline
 * edge light, a faint top sheen and a soft ambient shadow, floating over a calm, colour-lit backdrop
 * ([GradientBackground]). Compose has no backdrop blur before API 31, so the frosted look comes from the fill,
 * the sheen and the edge, not from blurring what is behind.
 */
@Composable
fun Modifier.glass(shape: Shape, elevated: Boolean = false): Modifier {
    val c = MediNestTheme.colors
    val dark = MediNestTheme.isDark
    // Gradient edge: bright top-left highlight fading through a faint brand tint, so sheets read as lit glass.
    val edge = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.26f else 0.95f),
            MediNestTheme.scheme.primary.copy(alpha = if (dark) 0.10f else 0.18f),
            Color.White.copy(alpha = if (dark) 0.05f else 0.4f),
        ),
    )
    val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = (if (dark) 0.05f else 0.30f) + (if (elevated) 0.05f else 0f)), Color.Transparent), endY = 220f)
    return this
        // No elevation shadow: on a translucent sheet Android draws it through the fill as a dark inner box.
        // Depth comes from the edge light and the sheen instead; [elevated] sheets get a slightly stronger sheen.
        .clip(shape)
        .background(c.glassFill)
        .background(sheen)
        .border(MediNestTheme.depth.glassBorder, edge, shape)
}

/** Large glass sheet for headers, forms and grouped content. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = MediNestTheme.shapes.large,
    contentPadding: Dp = MediNestTheme.spacing.lg,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.appear().glass(shape, elevated = true).padding(contentPadding), content = content)
}

/**
 * Entrance used by every glass sheet and card: it rises 24dp, grows from 94% and fades in with a soft spring the
 * first time it is shown, so each screen assembles itself instead of popping in. Skipped with reduced motion.
 */
@Composable
fun Modifier.appear(): Modifier {
    if (MediNestTheme.reducedMotion) return this
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { p.animateTo(1f, androidx.compose.animation.core.spring(0.72f, androidx.compose.animation.core.Spring.StiffnessMediumLow)) }
    return this.graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        translationY = (1f - p.value) * 24.dp.toPx()
        val s = 0.94f + 0.06f * p.value
        scaleX = s; scaleY = s
    }
}

/**
 * Glass tile for list rows, statistics and tappable cards. (Kept under its original name so every screen
 * picks up the glass style without call-site changes.)
 */
@Composable
fun NeuCard(
    modifier: Modifier = Modifier,
    shape: Shape = MediNestTheme.shapes.medium,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .appear()
            .then(if (onClick != null) Modifier.pressTilt() else Modifier)
            .glass(shape, elevated = false)
            .then(if (onClick != null) Modifier.clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick) else Modifier)
            .padding(MediNestTheme.spacing.lg),
        content = content,
    )
}

/** Alias that reads better in new code. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    NeuCard(modifier, onClick = onClick, content = content)

/**
 * The single most important action on a screen: a tinted glass pill. Solid accent body, a light top edge and a
 * soft coloured shadow; it settles slightly on press.
 */
@Composable
fun BrutalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MediNestTheme.scheme.primary,
    contentColor: Color = MediNestTheme.scheme.onPrimary,
) {
    val shape = androidx.compose.foundation.shape.CircleShape
    val interaction = remember { MutableInteractionSource() }
    val body = if (enabled) containerColor else MediNestTheme.scheme.surfaceVariant
    // Default (primary-coloured) calls get the brand Ocean-to-Mint gradient; explicit colours stay solid.
    val fill = if (enabled && containerColor == MediNestTheme.scheme.primary) Brush.horizontalGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary)
        else androidx.compose.ui.graphics.SolidColor(body)
    val fg = if (enabled && containerColor == MediNestTheme.scheme.primary) Color.White else contentColor
    Box(
        modifier
            .defaultMinSize(minHeight = MediNestTheme.spacing.minTouchTarget)
            .pressScale(interaction)
            .then(if (enabled) Modifier.shadow(12.dp, shape, ambientColor = body, spotColor = body) else Modifier)
            .clip(shape)
            .background(fill)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f))), shape)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) fg else MediNestTheme.scheme.onSurfaceVariant) {
            Text(text, style = MediNestTheme.typography.labelLarge)
        }
    }
}

/**
 * The backdrop every screen sits on: a quiet base gradient lit by soft aurora light fields (teal, blue, violet)
 * that drift very slowly, so the glass sheets above always have living colour to catch. With reduced motion the
 * fields stay still.
 */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = MediNestTheme.colors
    val accent = MediNestTheme.scheme.primary
    val dark = MediNestTheme.isDark
    val reduced = MediNestTheme.reducedMotion
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "aurora")
    val t by drift.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(18_000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "auroraT",
    )
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(c.gradientStart, c.gradientEnd)))
            .drawBehind {
                val k = if (reduced) 0.5f else t
                val w = size.width; val h = size.height
                fun field(color: Color, alpha: Float, x: Float, y: Float, r: Float) {
                    if (r > 1f) drawCircle(
                        Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = Offset(x, y), radius = r),
                        radius = r, center = Offset(x, y),
                    )
                }
                if (dark) {
                    field(Color(0xFF1B5C8C), 0.55f, w * (0.85f + 0.15f * k), 0f, w * 1.1f)
                    field(accent, 0.14f, w * (0.05f - 0.1f * k), h * (0.45f + 0.1f * k), w * 0.9f)
                    field(c.iconChipPurple, 0.10f, w * (0.7f + 0.2f * k), h * 0.95f, w * 0.8f)
                } else {
                    field(accent, 0.26f, w * (0.9f + 0.15f * k), h * (0.0f + 0.05f * k), w * 1.0f)
                    field(c.iconChipBlue, 0.13f, w * (0.0f + 0.12f * k), h * (0.40f + 0.12f * k), w * 0.9f)
                    field(c.iconChipPurple, 0.12f, w * (0.95f - 0.2f * k), h * (0.95f - 0.05f * k), w * 0.9f)
                }
            },
        content = content,
    )
}
