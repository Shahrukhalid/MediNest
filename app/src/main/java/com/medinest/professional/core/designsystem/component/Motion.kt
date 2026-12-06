package com.medinest.professional.core.designsystem.component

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
