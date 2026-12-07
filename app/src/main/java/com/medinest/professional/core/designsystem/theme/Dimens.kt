package com.medinest.professional.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4dp spacing grid. */
@Immutable
data class MediNestSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val screenPadding: Dp = 20.dp,
    val minTouchTarget: Dp = 48.dp,
)

/** Elevation and border values for the three surface styles. */
@Immutable
data class MediNestDepth(
    val neuOffset: Dp = 6.dp,
    val neuBlur: Dp = 14.dp,
    val brutalBorder: Dp = 2.dp,
    val brutalOffset: Dp = 4.dp,
    val glassBorder: Dp = 1.dp,
)

internal val MediNestShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

val LocalSpacing = staticCompositionLocalOf { MediNestSpacing() }
val LocalDepth = staticCompositionLocalOf { MediNestDepth() }
