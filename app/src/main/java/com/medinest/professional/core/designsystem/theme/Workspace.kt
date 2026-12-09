package com.medinest.professional.core.designsystem.theme

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * True in personal and family use (no clinic): screens use everyday words ("Doctor visits", "Family") and hide
 * clinic-only controls such as staff access and record numbers.
 */
val LocalPersonalMode = staticCompositionLocalOf { false }
