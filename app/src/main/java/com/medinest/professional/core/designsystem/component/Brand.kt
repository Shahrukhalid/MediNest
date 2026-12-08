package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/** The Nest mark on its own. [pulse] adds a soft breathing halo behind it (skipped when motion is reduced). */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier, pulse: Boolean = false) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (pulse && !MediNestTheme.reducedMotion) {
            val t = rememberInfiniteTransition(label = "mark-halo")
            val s by t.animateFloat(1f, 1.16f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "halo-scale")
            val a by t.animateFloat(0.35f, 0.08f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "halo-alpha")
            Box(
                Modifier.size(size * 1.15f).scale(s).alpha(a)
                    .background(MediNestTheme.colors.heroStart, RoundedCornerShape(size * 0.36f)),
            )
        }
        Image(painterResource(R.drawable.ic_medinest_mark), contentDescription = null, modifier = Modifier.size(size))
    }
}

/** "MediNest" in navy and teal (white and mint on dark backgrounds). */
@Composable
fun BrandWordmark(fontSize: TextUnit = 26.sp, modifier: Modifier = Modifier) {
    val dark = MediNestTheme.isDark
    val first = if (dark) Color.White else Color(0xFF14315A)
    val second = if (dark) Color(0xFF5EEAD4) else Color(0xFF17A89A)
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = first)) { append("Medi") }
            withStyle(SpanStyle(color = second)) { append("Nest") }
        },
        modifier = modifier,
        style = MediNestTheme.typography.headlineLarge.copy(fontSize = fontSize, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    )
}

/** Mark + wordmark + "Professional", stacked (splash, sign-in) or in a row (headers). */
@Composable
fun BrandLockup(modifier: Modifier = Modifier, stacked: Boolean = true, markSize: Dp = 88.dp, pulse: Boolean = true) {
    if (stacked) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BrandMark(markSize, pulse = pulse)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BrandWordmark(34.sp)
                Text(
                    "Professional",
                    style = MediNestTheme.typography.titleLarge,
                    color = if (MediNestTheme.isDark) Color(0xFFCFE3EE) else Color(0xFF14315A),
                )
            }
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BrandMark(markSize)
            BrandWordmark(22.sp)
        }
    }
}
