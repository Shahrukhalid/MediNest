package com.medinest.professional.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Brand palette (spec Part 4). Screens must never reference these directly; use theme tokens. */
internal object BrandPalette {
    val Navy = Color(0xFF101C2C)
    val Teal = Color(0xFF17A89A)
    val Mint = Color(0xFFD9F4EB)
    val Background = Color(0xFFF7F9FC)
    val MutedGray = Color(0xFF82909F)
    val Coral = Color(0xFFFF806F)

    val NavyDeep = Color(0xFF0B131E)
    val NavySurface = Color(0xFF16263A)
    val NavySurfaceHigh = Color(0xFF1E324A)
    val TealDark = Color(0xFF0F7F74)
    val TealLight = Color(0xFF5FD3C5)
    val White = Color(0xFFFFFFFF)
}

/**
 * Semantic and style tokens that Material 3's ColorScheme does not cover.
 * Clinical status colors are always paired with an icon or text, never color alone.
 */
@Immutable
data class MediNestExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val info: Color,
    val onInfo: Color,
    val infoContainer: Color,
    val critical: Color,
    val onCritical: Color,
    val criticalContainer: Color,
    val aiGenerated: Color,
    val aiGeneratedContainer: Color,
    val glassFill: Color,
    val glassBorder: Color,
    val neuShadowDark: Color,
    val neuShadowLight: Color,
    val brutalBorder: Color,
    val brutalShadow: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
)

internal val LightExtendedColors = MediNestExtendedColors(
    success = Color(0xFF1E8E5A),
    onSuccess = BrandPalette.White,
    successContainer = Color(0xFFD5F2E3),
    warning = Color(0xFFB26A00),
    onWarning = BrandPalette.White,
    warningContainer = Color(0xFFFFEBC7),
    info = Color(0xFF2F6FDB),
    onInfo = BrandPalette.White,
    infoContainer = Color(0xFFDDE8FB),
    critical = Color(0xFFC62828),
    onCritical = BrandPalette.White,
    criticalContainer = Color(0xFFFFDAD6),
    aiGenerated = Color(0xFF6B4FBB),
    aiGeneratedContainer = Color(0xFFECE5FF),
    glassFill = BrandPalette.White.copy(alpha = 0.62f),
    glassBorder = BrandPalette.White.copy(alpha = 0.85f),
    neuShadowDark = Color(0xFFA3B1C6).copy(alpha = 0.45f),
    neuShadowLight = BrandPalette.White,
    brutalBorder = BrandPalette.Navy,
    brutalShadow = BrandPalette.Navy,
    gradientStart = BrandPalette.Mint,
    gradientEnd = BrandPalette.Background,
)

internal val DarkExtendedColors = MediNestExtendedColors(
    success = Color(0xFF5BD49A),
    onSuccess = Color(0xFF003920),
    successContainer = Color(0xFF0E3B28),
    warning = Color(0xFFFFB952),
    onWarning = Color(0xFF452B00),
    warningContainer = Color(0xFF4A3300),
    info = Color(0xFF8DB4FF),
    onInfo = Color(0xFF002E6B),
    infoContainer = Color(0xFF173A70),
    critical = Color(0xFFFFB4AB),
    onCritical = Color(0xFF690005),
    criticalContainer = Color(0xFF93000A),
    aiGenerated = Color(0xFFCBBEFF),
    aiGeneratedContainer = Color(0xFF3A2D6B),
    glassFill = BrandPalette.NavySurface.copy(alpha = 0.55f),
    glassBorder = BrandPalette.White.copy(alpha = 0.12f),
    neuShadowDark = Color(0xFF050A11),
    neuShadowLight = Color(0xFF22354D).copy(alpha = 0.6f),
    brutalBorder = BrandPalette.TealLight,
    brutalShadow = Color(0xFF000000),
    gradientStart = BrandPalette.NavySurface,
    gradientEnd = BrandPalette.NavyDeep,
)

val LocalMediNestColors = staticCompositionLocalOf { LightExtendedColors }
