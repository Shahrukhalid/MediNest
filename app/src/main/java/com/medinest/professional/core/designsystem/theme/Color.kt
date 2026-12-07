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
    val heroStart: Color,
    val heroEnd: Color,
    val iconChipBlue: Color,
    val iconChipOrange: Color,
    val iconChipGreen: Color,
    val iconChipPurple: Color,
    val glassFill: Color,
    val glassBorder: Color,
    val neuShadowDark: Color,
    val neuShadowLight: Color,
    val brutalBorder: Color,
    val brutalShadow: Color,
    val gradientStart: Color,
    val gradientEnd: Color,
    /** Soft ambient shadow under glass sheets. */
    val glassShadow: Color,
)

internal val LightExtendedColors = MediNestExtendedColors(
    success = Color(0xFF4CAF50),
    onSuccess = BrandPalette.White,
    successContainer = Color(0xFFE3F5E4),
    warning = Color(0xFFF59E0B),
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
    heroStart = Color(0xFF1FB5A5),
    heroEnd = Color(0xFF0E8C80),
    iconChipBlue = Color(0xFF3D8BFD),
    iconChipOrange = Color(0xFFFF9F43),
    iconChipGreen = Color(0xFF17A89A),
    iconChipPurple = Color(0xFF8E6CF0),
    glassFill = BrandPalette.White.copy(alpha = 0.40f),
    glassBorder = BrandPalette.White.copy(alpha = 0.85f),
    neuShadowDark = Color(0xFFA3B1C6).copy(alpha = 0.45f),
    neuShadowLight = BrandPalette.White,
    brutalBorder = BrandPalette.Navy,
    brutalShadow = BrandPalette.Navy,
    gradientStart = Color(0xFFE2EEF1),
    gradientEnd = Color(0xFFDDE5EE),
    glassShadow = BrandPalette.Navy.copy(alpha = 0.22f),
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
    heroStart = Color(0xFF22C2B1),
    heroEnd = Color(0xFF0B6F66),
    iconChipBlue = Color(0xFF6AA6FF),
    iconChipOrange = Color(0xFFFFB36B),
    iconChipGreen = Color(0xFF4FD1C1),
    iconChipPurple = Color(0xFFB39BFF),
    glassFill = BrandPalette.NavySurfaceHigh.copy(alpha = 0.36f),
    glassBorder = BrandPalette.White.copy(alpha = 0.12f),
    neuShadowDark = Color(0xFF050A11),
    neuShadowLight = Color(0xFF22354D).copy(alpha = 0.6f),
    brutalBorder = BrandPalette.TealLight,
    brutalShadow = Color(0xFF000000),
    gradientStart = BrandPalette.NavySurface,
    gradientEnd = BrandPalette.NavyDeep,
    glassShadow = Color(0xFF000000).copy(alpha = 0.55f),
)

val LocalMediNestColors = staticCompositionLocalOf { LightExtendedColors }

/** One accent palette: primary for light and dark schemes plus the hero gradient. */
internal data class AccentPalette(
    val primaryLight: Color, val containerLight: Color, val primaryDark: Color, val containerDark: Color,
    val heroStart: Color, val heroEnd: Color, val heroStartDark: Color, val heroEndDark: Color,
)

internal fun accentPalette(a: com.medinest.professional.core.model.AccentTheme): AccentPalette = when (a) {
    com.medinest.professional.core.model.AccentTheme.EMERALD -> AccentPalette(
        BrandPalette.Teal, BrandPalette.Mint, BrandPalette.TealLight, BrandPalette.TealDark,
        Color(0xFF1FB5A5), Color(0xFF0E8C80), Color(0xFF22C2B1), Color(0xFF0B6F66))
    com.medinest.professional.core.model.AccentTheme.MEDICAL_BLUE -> AccentPalette(
        Color(0xFF1E7BE0), Color(0xFFDCEBFF), Color(0xFF7FB6FF), Color(0xFF184F8F),
        Color(0xFF2E9BF0), Color(0xFF1659C7), Color(0xFF3AA6F5), Color(0xFF123F8A))
    // Blue and green together: a teal-blue primary with a green-to-blue hero.
    com.medinest.professional.core.model.AccentTheme.OCEAN -> AccentPalette(
        Color(0xFF0B7FA6), Color(0xFFD6F1F4), Color(0xFF6FD0E6), Color(0xFF0B4F68),
        Color(0xFF18B39B), Color(0xFF1E6FD9), Color(0xFF2CC7AE), Color(0xFF1A4FA8))
    com.medinest.professional.core.model.AccentTheme.ROSE_PINK -> AccentPalette(
        Color(0xFFC72C67), Color(0xFFFFE0EB), Color(0xFFFF8FB6), Color(0xFF7A1E43),
        Color(0xFFF2689A), Color(0xFFC2185B), Color(0xFFFF7EAA), Color(0xFF8E1A48))
    com.medinest.professional.core.model.AccentTheme.ROYAL_PURPLE -> AccentPalette(
        Color(0xFF6D4FD8), Color(0xFFEAE3FF), Color(0xFFBBA6FF), Color(0xFF45309A),
        Color(0xFF8A6CF0), Color(0xFF5636C4), Color(0xFF9A80F5), Color(0xFF3B2690))
    com.medinest.professional.core.model.AccentTheme.SUNSET_ORANGE -> AccentPalette(
        Color(0xFFE5622E), Color(0xFFFFE4D6), Color(0xFFFFAA80), Color(0xFF8E3A15),
        Color(0xFFFF8A4C), Color(0xFFE0483A), Color(0xFFFF9A5C), Color(0xFFA33325))
}
