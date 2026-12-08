package com.medinest.professional.feature.onboarding

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.GradientBackground
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import kotlinx.coroutines.launch

private data class Page(val title: Int, val body: Int, val art: Int)

private val PAGES = listOf(
    Page(R.string.onb1_title, R.string.onb1_body, 0),
    Page(R.string.onb2_title, R.string.onb2_body, 1),
    Page(R.string.onb3_title, R.string.onb3_body, 2),
)

/** First-run introduction; animations are static when the system asks for reduced motion. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val sp = MediNestTheme.spacing
    GradientBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(sp.screenPadding)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.skip)) }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { i ->
                val p = PAGES[i]
                if (i == 0) {
                    // Brand splash, as in the design references: animated mark, wordmark, tagline and a stethoscope
                    // that draws itself in.
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        com.medinest.professional.core.designsystem.component.BrandLockup(markSize = 104.dp)
                        Spacer(Modifier.height(sp.md))
                        Text(
                            stringResource(R.string.tagline),
                            style = MediNestTheme.typography.bodyLarge,
                            color = MediNestTheme.scheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Spacer(Modifier.height(sp.lg))
                        Stethoscope(active = pager.currentPage == 0)
                    }
                    return@HorizontalPager
                }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Art(p.art, active = pager.currentPage == i)
                    Spacer(Modifier.height(sp.lg))
                    Text(stringResource(p.title), style = MediNestTheme.typography.headlineSmall)
                    Spacer(Modifier.height(sp.sm))
                    Text(stringResource(p.body), style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = sp.md), horizontalArrangement = Arrangement.Center) {
                repeat(PAGES.size) { i ->
                    Box(Modifier.padding(4.dp).size(if (pager.currentPage == i) 10.dp else 8.dp)
                        .background(if (pager.currentPage == i) MediNestTheme.scheme.primary else MediNestTheme.scheme.outlineVariant, CircleShape))
                }
            }
            val last = pager.currentPage == PAGES.lastIndex
            MediNestButton(stringResource(if (last) R.string.get_started else R.string.next), {
                if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Art(kind: Int, active: Boolean) {
    val reduced = MediNestTheme.reducedMotion
    val t = rememberInfiniteTransition(label = "art")
    val anim by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "phase")
    val phase = if (reduced || !active) 1f else anim
    val primary = MediNestTheme.scheme.primary
    val accent = MediNestTheme.colors.iconChipOrange
    val soft = MediNestTheme.scheme.primaryContainer
    Canvas(Modifier.size(180.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2
        drawCircle(soft, r * (0.85f + 0.08f * phase), c)
        when (kind) {
            0 -> { // records: stacked cards
                for (k in 0..2) {
                    val y = c.y - r * 0.35f + k * r * 0.3f
                    drawRoundRect(primary.copy(alpha = 0.35f + 0.25f * k), Offset(c.x - r * 0.45f, y), androidx.compose.ui.geometry.Size(r * 0.9f, r * 0.22f),
                        androidx.compose.ui.geometry.CornerRadius(12f))
                }
            }
            1 -> { // trend line drawing itself
                val path = Path()
                val pts = listOf(0f to 0.6f, 0.25f to 0.4f, 0.5f to 0.55f, 0.75f to 0.25f, 1f to 0.35f)
                val n = (1 + (pts.size - 1) * (if (reduced) 1f else phase)).toInt().coerceIn(2, pts.size)
                pts.take(n).forEachIndexed { i, (x, y) ->
                    val px = c.x - r * 0.6f + x * r * 1.2f; val py = c.y - r * 0.5f + y * r
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(path, primary, style = Stroke(10f, cap = StrokeCap.Round))
            }
            else -> { // shield with rotating spark: privacy and AI
                val shield = Path().apply {
                    moveTo(c.x, c.y - r * 0.55f); lineTo(c.x + r * 0.45f, c.y - r * 0.35f); lineTo(c.x + r * 0.35f, c.y + r * 0.3f)
                    lineTo(c.x, c.y + r * 0.55f); lineTo(c.x - r * 0.35f, c.y + r * 0.3f); lineTo(c.x - r * 0.45f, c.y - r * 0.35f); close()
                }
                drawPath(shield, primary)
                rotate(360f * phase, c) { drawCircle(accent, r * 0.1f, Offset(c.x + r * 0.7f, c.y)) }
            }
        }
    }
}

/** A stethoscope traced stroke by stroke (static when motion is reduced). */
@Composable
private fun Stethoscope(active: Boolean) {
    val reduced = MediNestTheme.reducedMotion
    val progress = remember { androidx.compose.animation.core.Animatable(if (reduced) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(active) {
        if (active && !reduced) { progress.snapTo(0f); progress.animateTo(1f, tween(1600, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    }
    val navy = if (MediNestTheme.isDark) Color(0xFFCFE3EE) else Color(0xFF14315A)
    val teal = Color(0xFF17A89A)
    Canvas(Modifier.size(width = 190.dp, height = 150.dp)) {
        val k = size.width / 190f
        val upper = Path().apply {
            moveTo(70 * k, 10 * k); lineTo(70 * k, 50 * k)
            cubicTo(70 * k, 84 * k, 120 * k, 84 * k, 120 * k, 50 * k); lineTo(120 * k, 10 * k)
        }
        val lower = Path().apply {
            moveTo(95 * k, 75 * k); lineTo(95 * k, 100 * k)
            cubicTo(95 * k, 140 * k, 155 * k, 140 * k, 155 * k, 100 * k); lineTo(155 * k, 84 * k)
        }
        listOf(upper, lower).forEach { p ->
            val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(p, false) }
            val part = Path()
            m.getSegment(0f, m.length * progress.value, part, true)
            drawPath(part, navy, style = Stroke(6 * k, cap = StrokeCap.Round))
        }
        val a = progress.value
        drawCircle(teal.copy(alpha = a), 5 * k, Offset(70 * k, 10 * k))
        drawCircle(teal.copy(alpha = a), 5 * k, Offset(120 * k, 10 * k))
        drawCircle(Color(0xFFE6F7F5).copy(alpha = a), 14 * k, Offset(155 * k, 70 * k))
        drawCircle(teal.copy(alpha = a), 14 * k, Offset(155 * k, 70 * k), style = Stroke(6 * k))
    }
}
