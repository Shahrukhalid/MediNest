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

    // MediNest Professional identity: Ocean Blue x Green Mint x Rose Pink on Deep Navy glass.
    // 2026 redesign: teal and navy, mint highlights, violet reserved for AI. Names kept so call sites don't change.
    val OceanBlue = Color(0xFF2B7FE0)
    val OceanBlueDeep = Color(0xFF1F66C2)
    val GreenMint = Color(0xFF2DD4BF)
    val GreenMintDeep = Color(0xFF0E7C86)
    val RosePink = Color(0xFF8B5CF6)
    val RosePinkDeep = Color(0xFF6D3FE0)
    val DeepNavy = Color(0xFF14315A)
    val DeepNavy2 = Color(0xFF0B1B2F)
    val Ink = Color(0xFF07111F)
    val SoftGlass = Color(0xFF16263A)
    val CloudWhite = Color(0xFFF8FAFC)
    val MutedText = Color(0xFF94A3B8)
    val WarningAmber = Color(0xFFF59E0B)
    val DangerRed = Color(0xFFEF4444)
    val BorderGlass = Color(0x24FFFFFF)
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
    success = Color(0xFF059669),
    onSuccess = BrandPalette.White,
    successContainer = Color(0xFFD1FAE5),
    warning = Color(0xFFD97706),
    onWarning = BrandPalette.White,
    warningContainer = Color(0xFFFEF3C7),
    info = BrandPalette.OceanBlueDeep,
    onInfo = BrandPalette.White,
    infoContainer = Color(0xFFE0F2FE),
    critical = Color(0xFFDC2626),
    onCritical = BrandPalette.White,
    criticalContainer = Color(0xFFFEE2E2),
    aiGenerated = BrandPalette.RosePinkDeep,
    aiGeneratedContainer = Color(0xFFFCE7F3),
    heroStart = Color(0xFF2DD4BF),
    heroEnd = Color(0xFF0E7C86),
    iconChipBlue = BrandPalette.OceanBlue,
    iconChipOrange = BrandPalette.WarningAmber,
    iconChipGreen = BrandPalette.Teal,
    iconChipPurple = BrandPalette.RosePink,
    glassFill = BrandPalette.White.copy(alpha = 0.70f),
    glassBorder = BrandPalette.White.copy(alpha = 0.95f),
    neuShadowDark = Color(0xFFA3B1C6).copy(alpha = 0.45f),
    neuShadowLight = BrandPalette.White,
    brutalBorder = BrandPalette.Navy,
    brutalShadow = BrandPalette.Navy,
    gradientStart = Color(0xFFE6F5F7),
    gradientEnd = Color(0xFFF3EFFA),
    glassShadow = BrandPalette.DeepNavy.copy(alpha = 0.10f),
)

internal val DarkExtendedColors = MediNestExtendedColors(
    success = BrandPalette.GreenMint,
    onSuccess = Color(0xFF003920),
    successContainer = Color(0xFF0B3B33),
    warning = BrandPalette.WarningAmber,
    onWarning = Color(0xFF452B00),
    warningContainer = Color(0xFF3D2E0A),
    info = BrandPalette.OceanBlue,
    onInfo = Color(0xFF002E6B),
    infoContainer = Color(0xFF0C3554),
    critical = BrandPalette.DangerRed,
    onCritical = Color(0xFF690005),
    criticalContainer = Color(0xFF3F1420),
    aiGenerated = BrandPalette.RosePink,
    aiGeneratedContainer = Color(0xFF3B1638),
    heroStart = Color(0xFF14B8A6),
    heroEnd = Color(0xFF155E75),
    iconChipBlue = BrandPalette.OceanBlue,
    iconChipOrange = BrandPalette.WarningAmber,
    iconChipGreen = BrandPalette.Teal,
    iconChipPurple = BrandPalette.RosePink,
    glassFill = Color(0xFFFFFFFF).copy(alpha = 0.08f),
    glassBorder = BrandPalette.BorderGlass,
    neuShadowDark = Color(0xFF050A11),
    neuShadowLight = Color(0xFF22354D).copy(alpha = 0.6f),
    brutalBorder = BrandPalette.TealLight,
    brutalShadow = Color(0xFF000000),
    gradientStart = BrandPalette.DeepNavy2,
    gradientEnd = BrandPalette.Ink,
    glassShadow = Color(0xFF000000).copy(alpha = 0.5f),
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
    // The MediNest identity (default): Ocean Blue primary, Ocean Blue to Green Mint gradient.
    com.medinest.professional.core.model.AccentTheme.OCEAN -> AccentPalette(
        Color(0xFF0E8F84), Color(0xFFD9F4EB), BrandPalette.GreenMint, Color(0xFF0E4F52),
        Color(0xFF2DD4BF), Color(0xFF0E7C86), Color(0xFF14B8A6), Color(0xFF155E75))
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


/** Brand gradients from the MediNest Professional identity. */
object BrandGradients {
    /** Primary actions: teal into navy, as on Get Started. */
    val Primary = listOf(Color(0xFF17A89A), Color(0xFF14315A))
    /** Hero cards: light teal to deep teal. */
    val Hero = listOf(Color(0xFF2DD4BF), Color(0xFF17A89A), Color(0xFF0E7C86))
    val Accent = listOf(Color(0xFF2DD4BF), Color(0xFF2B7FE0))
    val Background = listOf(BrandPalette.DeepNavy, BrandPalette.DeepNavy2)
    /** The AI assistant's violet glow. */
    val AiGlow = listOf(Color(0xFF8B5CF6), Color(0xFF2563EB))
    /** Logo mark stroke. */
    val Mark = listOf(Color(0xFF2DD4BF), Color(0xFF0E7C86))
}
