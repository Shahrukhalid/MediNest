package com.medinest.professional.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

/**
 * System sans-serif (Roboto on most devices) keeps the APK small, works offline and renders
 * clinical numerals clearly. A bundled brand font can replace [Brand] later without touching screens.
 */
private val Brand = FontFamily.SansSerif
private val Numeric = FontFamily.Monospace

internal val MediNestTypography = Typography(
    displaySmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Black, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.4.sp),
    labelMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
)

/** Clinical roles from spec Part 4 that Material's scale does not name. */
@Immutable
data class MediNestClinicalTypography(
    val pageTitle: TextStyle,
    val sectionHeading: TextStyle,
    val patientName: TextStyle,
    val medicalValue: TextStyle,
    val medicalUnit: TextStyle,
    val supporting: TextStyle,
    val fieldLabel: TextStyle,
    val document: TextStyle,
)

internal val ClinicalTypography = MediNestClinicalTypography(
    pageTitle = MediNestTypography.headlineMedium,
    sectionHeading = MediNestTypography.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
    patientName = MediNestTypography.titleLarge,
    medicalValue = TextStyle(fontFamily = Numeric, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, textAlign = TextAlign.Start),
    medicalUnit = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    supporting = MediNestTypography.bodyMedium,
    fieldLabel = MediNestTypography.labelMedium,
    document = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
)

val LocalClinicalTypography = staticCompositionLocalOf { ClinicalTypography }
