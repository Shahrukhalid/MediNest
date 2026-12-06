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
