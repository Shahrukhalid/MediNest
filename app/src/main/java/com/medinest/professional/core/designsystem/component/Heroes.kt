package com.medinest.professional.core.designsystem.component

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Gradient presets for page heroes, so each area of the app has its own calm colour. */
object HeroTones {
    val Teal = BrandGradients.Hero
    val Ocean = listOf(Color(0xFF38BDF8), Color(0xFF2B7FE0), Color(0xFF14315A))
    val Violet = listOf(Color(0xFFA78BFA), Color(0xFF8B5CF6), Color(0xFF4C2A9E))
    val Sunrise = listOf(Color(0xFFFBBF24), Color(0xFFF97316), Color(0xFFC2410C))
    val Rose = listOf(Color(0xFFFDA4AF), Color(0xFFF43F5E), Color(0xFF9F1239))
}

/**
 * Glass-and-gradient header for a screen: title, optional subtitle, a frosted icon badge and an optional trailing
 * action. Two light discs drift slowly behind the glass and a sheen crosses it once on entry; still with reduced
 * motion.
 */
@Composable
fun PageHero(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tone: List<Color> = HeroTones.Teal,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier.heroSurface(tone)
            .padding(20.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(48.dp).background(Color.White.copy(alpha = 0.20f), RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MediNestTheme.clinicalType.pageTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                    subtitle?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                trailing?.invoke(this)
            }
            content?.let { Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { it() } }
        }
    }
}

/**
 * The hero surface used by [PageHero] and custom headers: gradient fill, drifting light discs, top sheen, lit edge
 * and a slow sheen sweep, entering with a soft rise and scale. Still with reduced motion.
 */
@Composable
fun Modifier.heroSurface(tone: List<Color> = HeroTones.Teal, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(28.dp)): Modifier {
    val reduced = MediNestTheme.reducedMotion
    val drift = rememberInfiniteTransition(label = "heroDrift")
    val d by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Reverse), label = "heroD")
    val enter = remember { androidx.compose.animation.core.Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) enter.animateTo(1f, spring(0.8f, Spring.StiffnessLow)) }
    return this
        .fillMaxWidth()
        .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 24.dp.toPx(); scaleX = 0.96f + 0.04f * enter.value; scaleY = scaleX }
        .shadow(18.dp, shape, ambientColor = tone.last(), spotColor = tone.last())
        .clip(shape)
        .background(Brush.linearGradient(tone))
        .drawBehind {
            val k = if (reduced) 0.5f else d
            drawCircle(Color.White.copy(alpha = 0.12f), radius = size.height * 0.9f, center = Offset(size.width * (0.95f + 0.06f * k), size.height * (1.1f - 0.1f * k)))
            drawCircle(Color.White.copy(alpha = 0.09f), radius = size.height * 0.5f, center = Offset(size.width * (0.78f - 0.05f * k), -size.height * 0.15f))
            drawCircle(Color.White.copy(alpha = 0.05f), radius = size.height * 0.35f, center = Offset(size.width * 0.08f, size.height * (1.05f + 0.05f * k)))
        }
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent), endY = 240f))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.05f))), shape)
        .shimmerSweep()
}

/** Small frosted button for use on a [PageHero] (white text on translucent glass). */
@Composable
fun HeroButton(text: String, onClick: () -> Unit, icon: ImageVector? = null) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(interaction).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.22f)).border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        Text(text, style = MediNestTheme.typography.labelLarge, color = Color.White)
    }
}

/** Frosted stat on a hero: value over label. */
@Composable
fun HeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.16f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        AnimatedCount(value, MediNestTheme.typography.titleMedium, color = Color.White)
        Text(label, style = MediNestTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Horizontal strip of days (two weeks either side of [selected]). The selected day sits on a gradient pill that
 * pops in with a spring; today is marked with a dot. The strip keeps the selected day in view.
 */
@Composable
fun DateStrip(selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val reduced = MediNestTheme.reducedMotion
    val days = remember(selected) { (-14..14).map { selected.plusDays(it.toLong()) } }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = 11)
    LaunchedEffect(selected) { state.scrollToItem(11) }
    LazyRow(modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(days, key = { _, d -> d.toEpochDay() }) { _, d ->
            val on = d == selected
            val pop by animateFloatAsState(if (on && !reduced) 1.06f else 1f, if (reduced) tween(0) else spring(0.45f, Spring.StiffnessMediumLow), label = "dayPop")
            val interaction = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier.width(54.dp).graphicsLayer { scaleX = pop; scaleY = pop }.pressScale(interaction)
                    .then(
                        if (on) Modifier.shadow(10.dp, shape, ambientColor = MediNestTheme.scheme.primary, spotColor = MediNestTheme.scheme.primary)
                            .clip(shape).background(Brush.verticalGradient(BrandGradients.Primary))
                        else Modifier.glass(shape),
                    )
                    .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Tab) { onSelect(d) }
                    .semantics { this.selected = on }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val fg = if (on) Color.White else MediNestTheme.scheme.onSurface
                Text(d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MediNestTheme.typography.labelSmall, color = if (on) Color.White.copy(alpha = 0.85f) else MediNestTheme.scheme.onSurfaceVariant)
                Text(d.dayOfMonth.toString(), style = MediNestTheme.typography.titleMedium, color = fg)
                Box(Modifier.size(5.dp).background(if (d == today) (if (on) Color.White else MediNestTheme.scheme.primary) else Color.Transparent, CircleShape))
            }
        }
    }
}
