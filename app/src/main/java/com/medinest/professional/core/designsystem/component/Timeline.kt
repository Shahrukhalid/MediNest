package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class TimelineSpan(val label: String, val start: LocalDate, val end: LocalDate?, val active: Boolean)

private val SHORT = DateTimeFormatter.ofPattern("d MMM yy")

/**
 * Medication timeline: one bar per medicine from start to stop (or today), on a shared date axis. Bars grow in one
 * after another; tap a bar for its dates. Current medicines use the accent colour, stopped ones are muted.
 */
@Composable
fun MedicationTimeline(spans: List<TimelineSpan>, today: LocalDate, modifier: Modifier = Modifier) {
    if (spans.isEmpty()) return
    val reduced = MediNestTheme.reducedMotion
    val first = spans.minOf { it.start }.coerceAtMost(today.minusDays(7))
    val total = ChronoUnit.DAYS.between(first, today).coerceAtLeast(1).toFloat()
    val sorted = spans.sortedBy { it.start }
    var open by remember(spans) { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sorted.forEachIndexed { i, s ->
            val grow = remember(s) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(s) { if (!reduced) { delay(80L * i); grow.animateTo(1f, spring(0.75f, 120f)) } }
            val endDay = (s.end ?: today).coerceAtMost(today)
            val from = ChronoUnit.DAYS.between(first, s.start) / total
            val len = (ChronoUnit.DAYS.between(s.start, endDay).coerceAtLeast(1) / total).coerceAtMost(1f - from)
            val color = if (s.active) MediNestTheme.scheme.primary else MediNestTheme.scheme.outline
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { open = if (open == i) null else i }) {
                Text(s.label, style = MediNestTheme.typography.labelLarge, maxLines = 1)
                BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp).padding(top = 4.dp)) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight().background(MediNestTheme.scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(5.dp)))
                    Box(
                        Modifier.offset(x = maxWidth * from).width(maxWidth * len * grow.value).fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.65f), color)), RoundedCornerShape(5.dp))
                            .semantics { contentDescription = "${s.label}: ${SHORT.format(s.start)} to ${s.end?.let(SHORT::format) ?: "now"}" },
                    )
                }
                AnimatedVisibility(
                    open == i,
                    enter = if (reduced) fadeIn(tween(0)) else fadeIn() + expandVertically(),
                    exit = if (reduced) fadeOut(tween(0)) else fadeOut() + shrinkVertically(),
                ) {
                    Text(
                        "${SHORT.format(s.start)} → ${s.end?.let(SHORT::format) ?: "ongoing"} · ${ChronoUnit.DAYS.between(s.start, endDay)} days",
                        style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(SHORT.format(first), Modifier.weight(1f), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            Text(SHORT.format(today), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
    }
}

/**
 * Vertical record timeline: a line that draws itself downwards with a node for each entry popping in as the line
 * reaches it. [content] renders each entry beside its node.
 */
@Composable
fun <T> RecordTimeline(items: List<T>, color: @Composable (T) -> Color, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val reduced = MediNestTheme.reducedMotion
    val draw = remember(items) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(items) { if (!reduced) draw.animateTo(1f, tween((items.size * 90).coerceIn(500, 1600))) }
    val line = MediNestTheme.scheme.outlineVariant
    Column(modifier.fillMaxWidth()) {
        items.forEachIndexed { i, item ->
            val reached = draw.value >= i / items.size.toFloat()
            val pop = remember(item) { Animatable(if (reduced) 1f else 0f) }
            LaunchedEffect(reached) { if (reached && !reduced) pop.animateTo(1f, spring(0.45f, 300f)) }
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                val c = color(item)
                Canvas(Modifier.width(28.dp).fillMaxHeight()) {
                    val cx = size.width / 2
                    val segStart = i / items.size.toFloat()
                    val segEnd = (i + 1) / items.size.toFloat()
                    val local = ((draw.value - segStart) / (segEnd - segStart)).coerceIn(0f, 1f)
                    if (i < items.lastIndex) drawLine(line, Offset(cx, 14.dp.toPx()), Offset(cx, 14.dp.toPx() + (size.height - 14.dp.toPx()) * local), strokeWidth = 2.dp.toPx())
                    drawCircle(c.copy(alpha = 0.2f), 9.dp.toPx() * pop.value, Offset(cx, 14.dp.toPx()))
                    drawCircle(c, 5.dp.toPx() * pop.value, Offset(cx, 14.dp.toPx()))
                }
                Box(Modifier.weight(1f).padding(start = 6.dp, bottom = 10.dp).graphicsLayer { alpha = pop.value; translationX = (1f - pop.value) * 12.dp.toPx() }) {
                    content(item)
                }
            }
        }
    }
}
