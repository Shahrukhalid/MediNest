package com.medinest.professional.core.designsystem.theme

import androidx.compose.ui.graphics.luminance
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.medinest.professional.core.model.ThemeMode

private val LightScheme = lightColorScheme(
    primary = BrandPalette.OceanBlueDeep,
    onPrimary = BrandPalette.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFE0F2FE),
    onPrimaryContainer = BrandPalette.DeepNavy,
    secondary = BrandPalette.GreenMintDeep,
    onSecondary = BrandPalette.White,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFD1FAE5),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF064E3B),
    tertiary = BrandPalette.RosePinkDeep,
    onTertiary = BrandPalette.White,
    tertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFCE7F3),
    onTertiaryContainer = androidx.compose.ui.graphics.Color(0xFF831843),
    background = androidx.compose.ui.graphics.Color(0xFFF3F7FB),
    onBackground = BrandPalette.DeepNavy,
    surface = BrandPalette.White,
    onSurface = BrandPalette.DeepNavy,
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEAF1F8),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF475569),
    surfaceContainerLowest = BrandPalette.White,
    surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFFF8FBFE),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFFF2F7FC),
    surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFFF8FBFE),
    surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFFE6EEF7),
    outline = androidx.compose.ui.graphics.Color(0xFF94A3B8),
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFDCE5EF),
    error = BrandPalette.DangerRed,
    onError = BrandPalette.White,
)

private val DarkScheme = darkColorScheme(
    primary = BrandPalette.OceanBlue,
    onPrimary = BrandPalette.DeepNavy,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF0C4A6E),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFE0F2FE),
    secondary = BrandPalette.GreenMint,
    onSecondary = BrandPalette.DeepNavy,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFF064E3B),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFFD1FAE5),
    tertiary = BrandPalette.RosePink,
    onTertiary = BrandPalette.DeepNavy,
    tertiaryContainer = androidx.compose.ui.graphics.Color(0xFF831843),
    onTertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFCE7F3),
    background = BrandPalette.DeepNavy,
    onBackground = BrandPalette.CloudWhite,
    surface = androidx.compose.ui.graphics.Color(0xFF13294A),
    onSurface = BrandPalette.CloudWhite,
    surfaceVariant = BrandPalette.SoftGlass,
    onSurfaceVariant = BrandPalette.MutedText,
    surfaceContainerLowest = androidx.compose.ui.graphics.Color(0xFF081631),
    surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFF0F2445),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFF13294A),
    surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFF17304F),
    surfaceContainerHighest = androidx.compose.ui.graphics.Color(0xFF1D3858),
    outline = androidx.compose.ui.graphics.Color(0xFF64748B),
    outlineVariant = androidx.compose.ui.graphics.Color(0x24FFFFFF),
    error = BrandPalette.DangerRed,
    onError = BrandPalette.CloudWhite,
)

/** True when the user disabled animations system-wide; motion must then be skipped (spec Part 21). */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun MediNestTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: com.medinest.professional.core.model.AccentTheme = com.medinest.professional.core.model.AccentTheme.OCEAN,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(
        LocalMediNestColors provides accentPalette(accent).let { a ->
            if (dark) DarkExtendedColors.copy(heroStart = a.heroStartDark, heroEnd = a.heroEndDark)
            else LightExtendedColors.copy(heroStart = a.heroStart, heroEnd = a.heroEnd)
        },
        LocalClinicalTypography provides ClinicalTypography,
        LocalSpacing provides MediNestSpacing(),
        LocalDepth provides MediNestDepth(),
        LocalReducedMotion provides reducedMotion,
    ) {
        val a = accentPalette(accent)
        val scheme = if (dark) DarkScheme.copy(primary = a.primaryDark, primaryContainer = a.containerDark)
            else LightScheme.copy(primary = a.primaryLight, primaryContainer = a.containerLight)
        MaterialTheme(colorScheme = scheme, typography = MediNestTypography, shapes = MediNestShapes) {
            // Screens draw on the gradient background, not inside a Surface, so set the default text colour here.
            // Without this Text falls back to black, which made titles unreadable in the dark theme.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

/** Single access point for all design tokens: `MediNestTheme.colors.success`, etc. */
object MediNestTheme {
    val colors: MediNestExtendedColors
        @Composable @ReadOnlyComposable get() = LocalMediNestColors.current
    val scheme: ColorScheme
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme
    val typography: Typography
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography
    val clinicalType: MediNestClinicalTypography
        @Composable @ReadOnlyComposable get() = LocalClinicalTypography.current
    val shapes: Shapes
        @Composable @ReadOnlyComposable get() = MaterialTheme.shapes
    val spacing: MediNestSpacing
        @Composable @ReadOnlyComposable get() = LocalSpacing.current
    val depth: MediNestDepth
        @Composable @ReadOnlyComposable get() = LocalDepth.current
    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
    val isDark: Boolean
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f
}
