package com.medinest.professional.core.designsystem.component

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
private fun Modifier.glass(shape: Shape, elevated: Boolean): Modifier {
    val c = MediNestTheme.colors
    val dark = MediNestTheme.isDark
    val edge = Brush.linearGradient(
        listOf(Color.White.copy(alpha = if (dark) 0.22f else 0.95f), Color.White.copy(alpha = if (dark) 0.04f else 0.35f)),
    )
    val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.07f else 0.30f), Color.Transparent), endY = 220f)
    return this
        .then(if (elevated) Modifier.shadow(if (dark) 10.dp else 14.dp, shape, ambientColor = c.glassShadow, spotColor = c.glassShadow) else Modifier)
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
    Column(modifier.glass(shape, elevated = true).padding(contentPadding), content = content)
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
            .then(if (onClick != null) Modifier.pressScale(interaction) else Modifier)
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
    val shape = MediNestTheme.shapes.small
    val interaction = remember { MutableInteractionSource() }
    val body = if (enabled) containerColor else MediNestTheme.scheme.surfaceVariant
    Box(
        modifier
            .defaultMinSize(minHeight = MediNestTheme.spacing.minTouchTarget)
            .pressScale(interaction)
            .then(if (enabled) Modifier.shadow(10.dp, shape, ambientColor = body, spotColor = body) else Modifier)
            .clip(shape)
            .background(body)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f))), shape)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) contentColor else MediNestTheme.scheme.onSurfaceVariant) {
            Text(text, style = MediNestTheme.typography.labelLarge)
        }
    }
}

/**
 * The backdrop every screen sits on: a quiet base gradient lit by three wide, soft light fields (accent, cool blue,
 * warm coral) placed off-centre, so glass sheets have colour to catch. Static on purpose: calm, not a light show.
 */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = MediNestTheme.colors
    val accent = MediNestTheme.scheme.primary
    val dark = MediNestTheme.isDark
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(c.gradientStart, c.gradientEnd)))
            .drawBehind {
                val w = size.width; val h = size.height
                fun field(color: Color, alpha: Float, x: Float, y: Float, r: Float) = drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = Offset(x, y), radius = r),
                    radius = r, center = Offset(x, y),
                )
                field(accent, if (dark) 0.30f else 0.26f, w * 0.05f, h * 0.08f, w * 0.95f)
                field(c.iconChipBlue, if (dark) 0.22f else 0.18f, w * 1.0f, h * 0.42f, w * 0.85f)
                field(c.iconChipOrange, if (dark) 0.12f else 0.14f, w * 0.15f, h * 0.92f, w * 0.9f)
            },
        content = content,
    )
}
