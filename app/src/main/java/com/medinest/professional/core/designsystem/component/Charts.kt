package com.medinest.professional.core.designsystem.component

import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.CountBucket
import com.medinest.professional.core.model.Series
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val TIP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm")
private val AXIS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

fun fmtNum(v: Double): String = if (abs(v - Math.round(v)) < 1e-9) Math.round(v).toString() else String.format(Locale.ROOT, "%.1f", v)

@Composable
fun seriesColors(): List<Color> = with(MediNestTheme.colors) { listOf(heroEnd, iconChipOrange, iconChipBlue, iconChipPurple) }

/**
 * Line chart of recorded values: smooth curves with a soft gradient fill that draw themselves in once. Tap or drag
 * across the chart to read the nearest point (date, value, unit). An optional shaded band shows a reference interval
 * supplied by the caller. No motion with reduced motion.
 */
@Composable
fun LineChart(
    series: List<Series>,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    bandLow: Double? = null,
    bandHigh: Double? = null,
) {
    val all = series.flatMap { it.points }
    if (all.isEmpty()) return
    val colors = seriesColors()
    val reduced = MediNestTheme.reducedMotion
    val brandFace = com.medinest.professional.core.designsystem.theme.BrandTypeface.regular(androidx.compose.ui.platform.LocalContext.current)
    val progress = remember(series) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(series) { if (!reduced) progress.animateTo(1f, tween(1100, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    var selected by remember(series) { mutableStateOf<Pair<Int, Int>?>(null) }
    val ring by androidx.compose.animation.core.animateFloatAsState(if (selected != null) 1f else 0f, androidx.compose.animation.core.spring(0.5f, 400f), label = "ring")

    val minT = all.minOf { it.at.toEpochMilli() }
    val maxT = all.maxOf { it.at.toEpochMilli() }.let { if (it == minT) minT + 86_400_000 else it }
    val values = all.map { it.value } + listOfNotNull(bandLow, bandHigh)
    val pad = ((values.max() - values.min()) * 0.12).takeIf { it > 0 } ?: 1.0
    val minV = values.min() - pad
    val maxV = values.max() + pad
    val text = MediNestTheme.scheme.onSurfaceVariant
    val grid = MediNestTheme.scheme.outlineVariant.copy(alpha = 0.6f)
    val band = MediNestTheme.colors.successContainer
    val guide = MediNestTheme.scheme.onSurface.copy(alpha = 0.35f)

    fun nearest(px: Float, width: Float, left: Float): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestDist = Float.MAX_VALUE
        series.forEachIndexed { si, s ->
            s.points.forEachIndexed { pi, p ->
                val x = left + (width - left - 8f) * (p.at.toEpochMilli() - minT) / (maxT - minT).toFloat()
                val d = abs(x - px)
                if (d < bestDist) { bestDist = d; best = si to pi }
            }
        }
        return best
    }

    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(220.dp)
                .semantics { contentDescription = series.joinToString { "${it.name}: ${it.points.size} values" } }
                .pointerInput(series) { detectTapGestures { tap -> selected = nearest(tap.x, size.width.toFloat(), 44.dp.toPx()) } }
                .pointerInput(series) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> selected = nearest(o.x, size.width.toFloat(), 44.dp.toPx()) },
                    ) { change, _ -> change.consume(); selected = nearest(change.position.x, size.width.toFloat(), 44.dp.toPx()) }
                },
        ) {
            val left = 44.dp.toPx()
            val bottom = size.height - 22.dp.toPx()
            fun x(t: Long) = left + (size.width - left - 8f) * (t - minT) / (maxT - minT).toFloat()
            fun y(v: Double) = (bottom - (bottom - 8f) * ((v - minV) / (maxV - minV))).toFloat()
            val paint = android.graphics.Paint().apply { color = text.toArgb(); textSize = 24f; isAntiAlias = true; typeface = brandFace }
            (0..4).forEach { i ->
                val v = minV + (maxV - minV) * i / 4
                drawLine(grid, Offset(left, y(v)), Offset(size.width, y(v)), strokeWidth = 1f,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
                drawContext.canvas.nativeCanvas.drawText(fmtNum(v), 0f, y(v) + 8f, paint)
            }
            drawContext.canvas.nativeCanvas.drawText(AXIS_FMT.withZone(zone).format(java.time.Instant.ofEpochMilli(minT)), left, size.height - 2f, paint)
            val endLabel = AXIS_FMT.withZone(zone).format(java.time.Instant.ofEpochMilli(maxT))
            drawContext.canvas.nativeCanvas.drawText(endLabel, size.width - paint.measureText(endLabel), size.height - 2f, paint)
            if (bandLow != null || bandHigh != null) {
                val top = y(bandHigh ?: maxV)
                val bot = y(bandLow ?: minV)
                drawRect(band.copy(alpha = 0.45f), Offset(left, top), Size(size.width - left, bot - top))
            }
            val clipX = left + (size.width - left) * progress.value
            series.forEachIndexed { si, s ->
                val c = colors[si % colors.size]
                val pts = s.points.map { Offset(x(it.at.toEpochMilli()), y(it.value)) }
                val path = smoothPath(pts)
                // Soft fill under the curve, revealed with the line.
                if (pts.size > 1) {
                    val fill = Path().apply { addPath(path); lineTo(pts.last().x, bottom); lineTo(pts.first().x, bottom); close() }
                    drawContext.canvas.save()
                    drawContext.canvas.clipRect(0f, 0f, clipX, size.height)
                    drawPath(fill, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.copy(alpha = 0.28f), Color.Transparent), startY = 0f, endY = bottom))
                    drawContext.canvas.restore()
                }
                val measure = PathMeasure().apply { setPath(path, false) }
                val partial = Path().also { measure.getSegment(0f, measure.length * progress.value, it, true) }
                drawPath(if (pts.size > 1) partial else path, c, style = Stroke(width = 5f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                pts.forEach { p -> if (p.x <= clipX) { drawCircle(Color.White, 7f, p); drawCircle(c, 5f, p) } }
            }
            selected?.let { (si, pi) ->
                val p = series.getOrNull(si)?.points?.getOrNull(pi) ?: return@let
                val o = Offset(x(p.at.toEpochMilli()), y(p.value))
                drawLine(guide, Offset(o.x, 8f), Offset(o.x, bottom), strokeWidth = 2f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                val c = colors[si % colors.size]
                drawCircle(c.copy(alpha = 0.22f), 10f + 12f * ring, o)
                drawCircle(Color.White, 9f, o)
                drawCircle(c, 6.5f, o)
            }
        }
        androidx.compose.animation.AnimatedContent(selected, label = "tip") { sel ->
            val s = sel?.let { series.getOrNull(it.first) }
            val p = sel?.let { s?.points?.getOrNull(it.second) }
            if (s != null && p != null) Text(
                "${s.name}: ${fmtNum(p.value)} ${s.unit} · ${TIP_FMT.withZone(zone).format(p.at)}${p.label?.let { " · $it" } ?: ""}",
                style = MediNestTheme.typography.labelMedium,
                modifier = Modifier.glass(MediNestTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp),
            ) else Text(" ", style = MediNestTheme.typography.labelMedium)
        }
        Legend(series.mapIndexed { i, s -> "${s.name} (${s.unit})" to colors[i % colors.size] })
    }
}

/** Smooth curve through the points (horizontal-tangent cubic segments; never overshoots in time). */
internal fun smoothPath(pts: List<Offset>): Path = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        val a = pts[i - 1]; val b = pts[i]
        val mx = (a.x + b.x) / 2
        cubicTo(mx, a.y, mx, b.y, b.x, b.y)
    }
}

@Composable
fun Legend(items: List<Pair<String, Color>>) {
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { (label, c) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(10.dp).background(c, CircleShape))
                Text(label, style = MediNestTheme.typography.labelSmall)
            }
        }
    }
}

/** Vertical bars for counts per period; tap a bar to read its exact count. */
@Composable
fun BarChart(buckets: List<CountBucket>, labelFormat: DateTimeFormatter, modifier: Modifier = Modifier, unitLabel: String = "") {
    if (buckets.isEmpty()) return
    val color = MediNestTheme.colors.heroEnd
    val text = MediNestTheme.scheme.onSurfaceVariant
    val max = (buckets.maxOf { it.count }).coerceAtLeast(1)
    val reduced = MediNestTheme.reducedMotion
    val brandFace = com.medinest.professional.core.designsystem.theme.BrandTypeface.regular(androidx.compose.ui.platform.LocalContext.current)
    // Each bar grows on its own spring, a few milliseconds after its left neighbour.
    val grow = remember(buckets) { buckets.map { Animatable(if (reduced) 1f else 0f) } }
    LaunchedEffect(buckets) {
        if (!reduced) grow.forEachIndexed { i, a -> launch { kotlinx.coroutines.delay(i * 35L); a.animateTo(1f, androidx.compose.animation.core.spring(0.6f, 200f)) } }
    }
    var selected by remember(buckets) { mutableStateOf<Int?>(null) }
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(180.dp)
                .semantics { contentDescription = buckets.joinToString { "${labelFormat.format(it.start)}: ${it.count}" } }
                .pointerInput(buckets) {
                    detectTapGestures { tap -> selected = ((tap.x / size.width) * buckets.size).toInt().coerceIn(0, buckets.lastIndex) }
                },
        ) {
            val slot = size.width / buckets.size
            val bottom = size.height - 22.dp.toPx()
            val paint = android.graphics.Paint().apply { this.color = text.toArgb(); textSize = 22f; isAntiAlias = true; typeface = brandFace }
            buckets.forEachIndexed { i, b ->
                val h = (bottom - 6f) * b.count / max * grow[i].value
                drawRoundRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color.copy(alpha = if (selected == i) 1f else 0.85f), color.copy(alpha = if (selected == i) 0.75f else 0.45f)), startY = bottom - h, endY = bottom),
                    Offset(i * slot + slot * 0.18f, bottom - h), Size(slot * 0.64f, h), androidx.compose.ui.geometry.CornerRadius(slot * 0.16f),
                )
                if (buckets.size <= 12 || i % (buckets.size / 6 + 1) == 0) {
                    drawContext.canvas.nativeCanvas.drawText(labelFormat.format(b.start), i * slot, size.height - 2f, paint)
                }
            }
        }
        selected?.let { i -> buckets.getOrNull(i)?.let { Text("${labelFormat.format(it.start)}: ${it.count} $unitLabel", style = MediNestTheme.typography.labelMedium) } }
    }
}
