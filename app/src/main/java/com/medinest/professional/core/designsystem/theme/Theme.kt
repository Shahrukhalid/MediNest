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
    primary = BrandPalette.Teal,
    onPrimary = BrandPalette.White,
    primaryContainer = BrandPalette.Mint,
    onPrimaryContainer = BrandPalette.Navy,
    secondary = BrandPalette.Navy,
    onSecondary = BrandPalette.White,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE3E9F2),
    onSecondaryContainer = BrandPalette.Navy,
    tertiary = BrandPalette.Coral,
    onTertiary = BrandPalette.Navy,
    background = BrandPalette.Background,
    onBackground = BrandPalette.Navy,
    surface = BrandPalette.White,
    onSurface = BrandPalette.Navy,
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEDF1F6),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF55636F),
    outline = BrandPalette.MutedGray,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFFD3DAE3),
    error = androidx.compose.ui.graphics.Color(0xFFBA1A1A),
    onError = BrandPalette.White,
)

private val DarkScheme = darkColorScheme(
    primary = BrandPalette.TealLight,
    onPrimary = androidx.compose.ui.graphics.Color(0xFF00382F),
    primaryContainer = BrandPalette.TealDark,
    onPrimaryContainer = BrandPalette.Mint,
    secondary = androidx.compose.ui.graphics.Color(0xFFB8C7DA),
    onSecondary = BrandPalette.Navy,
    secondaryContainer = BrandPalette.NavySurfaceHigh,
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE6F3),
    tertiary = BrandPalette.Coral,
    onTertiary = BrandPalette.Navy,
    background = BrandPalette.NavyDeep,
    onBackground = androidx.compose.ui.graphics.Color(0xFFE4EAF2),
    surface = BrandPalette.NavySurface,
    onSurface = androidx.compose.ui.graphics.Color(0xFFE4EAF2),
    surfaceVariant = BrandPalette.NavySurfaceHigh,
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFA9B6C4),
    outline = BrandPalette.MutedGray,
    outlineVariant = androidx.compose.ui.graphics.Color(0xFF2C3E55),
    error = androidx.compose.ui.graphics.Color(0xFFFFB4AB),
    onError = androidx.compose.ui.graphics.Color(0xFF690005),
)

/** True when the user disabled animations system-wide; motion must then be skipped (spec Part 21). */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun MediNestTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: com.medinest.professional.core.model.AccentTheme = com.medinest.professional.core.model.AccentTheme.EMERALD,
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
