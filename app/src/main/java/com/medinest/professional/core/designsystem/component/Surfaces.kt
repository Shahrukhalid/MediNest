package com.medinest.professional.core.designsystem.component

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * Glassmorphism: translucent layered panel for overlays, headers and hero areas.
 * Compose has no backdrop blur before API 31, so the frosted look comes from a translucent fill,
 * a light sheen gradient and a hairline border over the app's gradient background.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = MediNestTheme.shapes.large,
    contentPadding: Dp = MediNestTheme.spacing.lg,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MediNestTheme.colors
    Column(
        modifier
            .clip(shape)
            .background(c.glassFill)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent)))
            .border(MediNestTheme.depth.glassBorder, c.glassBorder, shape)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Neumorphism: soft dual-shadow card for tactile, read-mostly surfaces such as statistic tiles.
 * Shadows need hardware shadow-layer support (API 28+); older devices get a flat card.
 */
@Composable
fun NeuCard(
    modifier: Modifier = Modifier,
    shape: Shape = MediNestTheme.shapes.medium,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MediNestTheme.colors
    val depth = MediNestTheme.depth
    val surface = MediNestTheme.scheme.surface
    val radius = 16.dp
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressScale(interaction) else Modifier)
            .drawBehind {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@drawBehind
                val off = depth.neuOffset.toPx()
                val blur = depth.neuBlur.toPx()
                val r = radius.toPx()
                drawIntoCanvas { canvas ->
                    val paint = android.graphics.Paint().apply { isAntiAlias = true; color = surface.toArgb() }
                    paint.setShadowLayer(blur, off, off, c.neuShadowDark.toArgb())
                    canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint)
                    paint.setShadowLayer(blur, -off, -off, c.neuShadowLight.toArgb())
                    canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint)
                }
            }
            .clip(shape)
            .background(surface)
            .then(if (onClick != null) Modifier.clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick) else Modifier)
            .padding(MediNestTheme.spacing.lg),
        content = content,
    )
}

/**
 * Neubrutalism: reserved for the single most important action on a screen.
 * Bold border plus a hard offset shadow that collapses on press.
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
    val depth = MediNestTheme.depth
    val c = MediNestTheme.colors
    val shape = MediNestTheme.shapes.small
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val target = if (pressed || !enabled) 0.dp else depth.brutalOffset
    val offset by animateDpAsState(
        target,
        if (MediNestTheme.reducedMotion) snap() else spring(stiffness = 900f),
        label = "brutalOffset",
    )

    Box(
        modifier
            .padding(end = depth.brutalOffset, bottom = depth.brutalOffset)
            .defaultMinSize(minHeight = MediNestTheme.spacing.minTouchTarget),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .offset(depth.brutalOffset, depth.brutalOffset)
                .background(c.brutalShadow, shape),
        )
        Box(
            Modifier
                .offset(x = depth.brutalOffset - offset, y = depth.brutalOffset - offset)
                .clip(shape)
                .background(if (enabled) containerColor else MediNestTheme.scheme.surfaceVariant)
                .border(depth.brutalBorder, c.brutalBorder, shape)
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) contentColor else MediNestTheme.scheme.onSurfaceVariant) {
                Text(text, style = MediNestTheme.typography.labelLarge)
            }
        }
    }
}

/** Full-screen gradient backdrop that gives glass panels something to sit on. */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = MediNestTheme.colors
    Box(
        modifier.background(Brush.verticalGradient(listOf(c.gradientStart, c.gradientEnd), endY = 1400f)),
        content = content,
    )
}
