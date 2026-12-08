package com.medinest.professional.core.designsystem.component

import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/**
 * Save confirmation: a check mark that draws itself with a spring pop. It appears only after the save actually
 * succeeded (callers pass the real result) and is announced to screen readers. Static with reduced motion.
 */
@Composable
fun SavedConfirmation(visible: Boolean, text: String, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    AnimatedVisibility(
        visible,
        modifier.semantics { liveRegion = LiveRegionMode.Polite },
        enter = if (reduced) fadeIn(tween(0)) else scaleIn(spring(Spring.DampingRatioMediumBouncy)) + fadeIn(),
        exit = fadeOut(),
    ) {
        val progress = remember { Animatable(if (reduced) 1f else 0f) }
        LaunchedEffect(Unit) { if (!reduced) progress.animateTo(1f, tween(450)) }
        val color = MediNestTheme.colors.success
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(28.dp)) {
                drawCircle(color.copy(alpha = 0.15f))
                val path = Path().apply { moveTo(size.width * 0.27f, size.height * 0.52f); lineTo(size.width * 0.44f, size.height * 0.68f); lineTo(size.width * 0.74f, size.height * 0.36f) }
                val measure = PathMeasure().apply { setPath(path, false) }
                val partial = Path().also { measure.getSegment(0f, measure.length * progress.value, it, true) }
                drawPath(partial, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            }
            Text(text, Modifier.padding(start = 8.dp), color = color, style = MediNestTheme.typography.labelLarge)
        }
    }
}

/** Spring "press" feedback for tappable surfaces; no movement when reduced motion is on. */
@Composable
fun Modifier.pressScale(interaction: androidx.compose.foundation.interaction.MutableInteractionSource): Modifier {
    val reduced = MediNestTheme.reducedMotion
    val pressed by interaction.collectIsPressedAsState()
    val s by androidx.compose.animation.core.animateFloatAsState(if (pressed && !reduced) 0.97f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/**
 * Premium touch response for tappable cards: the card tilts in 3D toward the finger (up to 7 degrees), sinks
 * slightly, and catches a light glare where it is pressed; on release it springs back flat. The gesture is only
 * observed, never consumed, so the card's own click still works. Still with reduced motion.
 */
@Composable
fun Modifier.pressTilt(): Modifier {
    if (MediNestTheme.reducedMotion) return this
    val rx = remember { Animatable(0f) }
    val ry = remember { Animatable(0f) }
    val sink = remember { Animatable(1f) }
    val glare = remember { Animatable(0f) }
    var touch by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val soft = spring<Float>(0.5f, Spring.StiffnessMediumLow)
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                fun aim(p: androidx.compose.ui.geometry.Offset) {
                    touch = p
                    val nx = ((p.x / size.width) - 0.5f).coerceIn(-0.5f, 0.5f)
                    val ny = ((p.y / size.height) - 0.5f).coerceIn(-0.5f, 0.5f)
                    scope.launch { ry.animateTo(nx * 14f, spring(0.8f, Spring.StiffnessMedium)) }
                    scope.launch { rx.animateTo(-ny * 14f, spring(0.8f, Spring.StiffnessMedium)) }
                }
                aim(down.position)
                scope.launch { sink.animateTo(0.975f, spring(0.8f, Spring.StiffnessMedium)) }
                scope.launch { glare.animateTo(1f, tween(140)) }
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    aim(c.position)
                }
                scope.launch { rx.animateTo(0f, soft) }
                scope.launch { ry.animateTo(0f, soft) }
                scope.launch { sink.animateTo(1f, soft) }
                scope.launch { glare.animateTo(0f, tween(380)) }
            }
        }
        .graphicsLayer {
            rotationX = rx.value; rotationY = ry.value
            scaleX = sink.value; scaleY = sink.value
            cameraDistance = 14f * density
        }
        .drawWithContent {
            drawContent()
            if (glare.value > 0f && size.maxDimension > 1f) drawRect(
                androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f * glare.value), androidx.compose.ui.graphics.Color.Transparent),
                    center = touch, radius = size.maxDimension * 0.6f,
                ),
            )
        }
}

/** Counts up to a number that came from the database (never animates past it). Plain text for non-numbers. */
@Composable
fun AnimatedCount(value: String?, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    val target = value?.toIntOrNull()
    val animate = target != null && !MediNestTheme.reducedMotion
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target, animate) { if (target != null) { if (animate) anim.animateTo(target.toFloat(), tween(700)) else anim.snapTo(target.toFloat()) } }
    if (target == null) Text(value ?: "—", modifier, style = style, color = color)
    else Text(anim.value.toInt().toString(), modifier.semantics { contentDescription = target.toString() }, style = style, color = color)
}

enum class OrbState { Off, Idle, Working }

/**
 * The AI assistant's presence: a soft orb that breathes when ready and swirls while it is working.
 * Purely decorative (no data); static when reduced motion is on.
 */
@Composable
fun AiOrb(state: OrbState, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 56.dp) {
    val reduced = MediNestTheme.reducedMotion
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "orb")
    val breath by t.animateFloat(0.92f, 1.04f, androidx.compose.animation.core.infiniteRepeatable(tween(1800), androidx.compose.animation.core.RepeatMode.Reverse), label = "breath")
    val b = if (reduced || state == OrbState.Off) 1f else breath
    // A glass bead lit by the AI Glow gradient (Ocean to Rose): a slow pulse ring while working, still otherwise.
    val accent = MediNestTheme.scheme.primary
    val tint = if (state == OrbState.Off) MediNestTheme.scheme.outline else accent
    val ring = if (state == OrbState.Working && !reduced) (b - 0.92f) / 0.12f else 0f
    Canvas(modifier.size(size).semantics { contentDescription = "AI ${state.name.lowercase()}" }) {
        val r = this.size.minDimension / 2 * 0.86f
        if (ring > 0f) drawCircle(tint.copy(alpha = 0.25f * (1f - ring)), r * (1f + 0.14f * ring), style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.08f))
        if (state == OrbState.Off) drawCircle(tint.copy(alpha = 0.22f), r)
        else drawCircle(androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.AiGlow.map { it.copy(alpha = 0.55f) }), r)
        drawCircle(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f), androidx.compose.ui.graphics.Color.Transparent), startY = center.y - r, endY = center.y + r * 0.2f), r)
        drawCircle(if (state == OrbState.Off) tint else androidx.compose.ui.graphics.Color.White, r * 0.30f)
        drawCircle(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f), r, style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.05f))
    }
}
