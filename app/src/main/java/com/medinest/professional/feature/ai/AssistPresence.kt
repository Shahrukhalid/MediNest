package com.medinest.professional.feature.ai

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What MediNest Assist is doing, shown by the presence's colour, rhythm and status line. */
enum class AssistMood(val status: String) { READY("READY"), THINKING("THINKING"), RESPONDING("RESPONDING") }

private data class Ripple(val at: Offset, val startNanos: Long)

/**
 * MediNest Assist's living presence: a core drawn in fine contour lines around a glowing centre, inside a field of
 * drifting particles. Ready: a calm teal breath. Thinking: violet, faster, with rings pulsing outward.
 * Responding: warm amber, the contours ripple as if speaking. Tapping sends a ripple from the touch point.
 * With reduced motion the presence is drawn still.
 */
@Composable
fun AssistPresence(greeting: String, subtitle: String, mood: AssistMood, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val haptics = LocalHapticFeedback.current
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reduced) { if (!reduced) while (true) withFrameNanos { now = it } }
    val ripples = remember { mutableStateListOf<Ripple>() }

    val core by animateColorAsState(
        when (mood) { AssistMood.READY -> Color(0xFF2DD4BF); AssistMood.THINKING -> Color(0xFFA78BFA); AssistMood.RESPONDING -> Color(0xFFFF9F43) },
        tween(700), label = "core",
    )
    val energy by animateFloatAsState(when (mood) { AssistMood.READY -> 0.25f; AssistMood.THINKING -> 0.6f; AssistMood.RESPONDING -> 1f }, tween(700), label = "energy")
    val appear = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) appear.animateTo(1f, tween(1200, easing = LinearEasing)) }

    val particles = remember {
        val r = java.util.Random(7)
        List(150) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 1.6f) }
    }
    val shape = RoundedCornerShape(30.dp)
    Box(
        modifier.fillMaxWidth().height(330.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF0B1B2F), Color(0xFF06101D))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.03f))), shape)
            .semantics { contentDescription = "MediNest Assist, ${mood.status.lowercase()}" },
    ) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { p ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ripples += Ripple(p, System.nanoTime())
                    if (ripples.size > 6) ripples.removeAt(0)
                }
            },
        ) {
            val t = if (reduced) 0f else (now % 600_000_000_000L) / 1_000_000_000f
            val a = appear.value
            val c = Offset(size.width / 2f, size.height * 0.40f)
            val base = size.minDimension * 0.24f

            // Ambient glow behind the core.
            if (base > 1f) drawCircle(Brush.radialGradient(listOf(core.copy(alpha = 0.32f * a), Color.Transparent), center = c, radius = base * 2.6f), base * 2.6f, c)

            // Drifting particles: they orbit the core slowly and rise, denser near it; they twinkle.
            particles.forEach { p ->
                val ang = p[0] * 2f * PI.toFloat() + t * 0.05f * p[3]
                val dist = base * (1.1f + p[1] * 2.4f) + sin(t * 0.6f + p[2] * 10f) * 6f
                val rise = ((p[2] + t * 0.015f * p[3]) % 1f)
                val pos = Offset(c.x + cos(ang) * dist, c.y + sin(ang) * dist * 0.62f - rise * 40f)
                val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 2f * p[3] + p[0] * 20f))
                drawCircle(Color(0xFF9EE7F5).copy(alpha = 0.55f * tw * a * (1f - p[1] * 0.5f)), radius = 0.7f + p[3] * 0.8f, center = pos)
            }

            // Contour lines: closed curves gently deformed by travelling waves; stronger while speaking.
            val rings = 15
            for (k in 0 until rings) {
                val f = k / (rings - 1f)
                val radius = base * (0.35f + f * 0.95f) * (0.85f + 0.15f * a)
                val path = Path()
                val steps = 96
                for (s in 0..steps) {
                    val th = s / steps.toFloat() * 2f * PI.toFloat()
                    val wave = sin(th * 3f + t * (0.8f + energy * 2.2f) + f * 4f) * 0.05f +
                        sin(th * 5f - t * (1.1f + energy * 3f) + f * 7f) * 0.03f * (0.4f + energy)
                    val speak = if (energy > 0.8f) (sin(t * 11f) * 0.5f + sin(t * 17f + f * 3f) * 0.5f) * 0.025f * (1f - f) else 0f
                    val rr = radius * (1f + wave * (0.5f + energy) + speak)
                    val pt = Offset(c.x + cos(th) * rr, c.y + sin(th) * rr * 1.08f)
                    if (s == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                val lineColor = androidx.compose.ui.graphics.lerp(core, Color(0xFF7DD3FC), f)
                drawPath(path, lineColor.copy(alpha = (0.75f - f * 0.45f) * a), style = Stroke(width = 1.1f.dp.toPx(), cap = StrokeCap.Round))
            }

            // Energy core: breathes when ready, pulses faster while thinking, flickers with "speech" when responding.
            val pulse = 1f + 0.06f * sin(t * (1.4f + energy * 4f)) + if (energy > 0.8f) 0.05f * sin(t * 13f) * sin(t * 7f) else 0f
            // A radial gradient must have a positive radius (Android throws otherwise), so the core is skipped until it
            // has grown past a pixel during the entrance.
            val coreR = base * 0.55f * pulse * a
            if (coreR > 1f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), core, core.copy(alpha = 0f)), center = c, radius = coreR), coreR, c)

            // Outward rings while thinking or responding.
            if (energy > 0.4f) for (i in 0 until 3) {
                val ph = ((t * 0.45f + i / 3f) % 1f)
                drawCircle(core.copy(alpha = (1f - ph) * 0.35f * energy), base * (1.3f + ph * 1.6f), c, style = Stroke(1.dp.toPx()))
            }

            // Tap ripples.
            ripples.forEach { r ->
                val age = ((now - r.startNanos) / 1_000_000_000f).coerceAtLeast(0f)
                if (age < 1.2f) drawCircle(core.copy(alpha = (1f - age / 1.2f) * 0.6f), 8.dp.toPx() + age * 140.dp.toPx(), r.at, style = Stroke(1.5.dp.toPx()))
            }
        }

        Text(
            "MEDINEST ASSIST · ${mood.status}", color = core.copy(alpha = 0.9f), fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.5.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
        )
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp, start = 20.dp, end = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(greeting, style = MediNestTheme.typography.titleLarge, color = Color.White, textAlign = TextAlign.Center)
            Text(subtitle, style = MediNestTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
        }
    }
}
