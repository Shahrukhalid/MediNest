package com.medinest.professional.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.medinest.professional.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

/**
 * Titles in Instrument Serif; text, labels and numbers in Instrument Sans (SIL OFL, static instances 400–700 plus a condensed display cut, from the variable font) per the MediNest design system.
 * Missing glyphs fall back to the system font. Medical values use tabular figures so columns align.
 */
/** Instrument Serif (SIL OFL): the display face for titles, greetings and names; a single regular cut. */
private val Display = FontFamily(Font(R.font.instrument_serif, FontWeight.Normal))

private val Brand = FontFamily(
    // Instrument Sans (SIL OFL): a precise grotesk. Text weights at normal width; the display cut used for large
    // titles is a slightly condensed semibold, which gives headlines their tighter, more editorial shape.
    Font(R.font.instrument_sans_400, FontWeight.Normal),
    Font(R.font.instrument_sans_500, FontWeight.Medium),
    Font(R.font.instrument_sans_600, FontWeight.SemiBold),
    Font(R.font.instrument_sans_700, FontWeight.Bold),
    Font(R.font.instrument_sans_display, FontWeight.ExtraBold),
    Font(R.font.instrument_sans_display, FontWeight.Black),
)
private const val TABULAR = "tnum"

/**
 * Every Material slot is set so no text ever falls back to the system font: the whole app, charts and printed
 * documents use Instrument Sans.
 */
internal val MediNestTypography = Typography(
    displayLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 60.sp, lineHeight = 64.sp, letterSpacing = (-0.6).sp, fontFeatureSettings = TABULAR),
    displayMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 50.sp, lineHeight = 54.sp, letterSpacing = (-0.5).sp, fontFeatureSettings = TABULAR),
    headlineLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 38.sp, lineHeight = 42.sp, letterSpacing = (-0.3).sp),
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.1).sp),
    titleMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.5.sp),
    bodySmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.15.sp),
    labelSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp),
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
    sectionHeading = MediNestTypography.titleLarge,
    patientName = MediNestTypography.titleLarge,
    medicalValue = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, textAlign = TextAlign.Start, fontFeatureSettings = TABULAR),
    medicalUnit = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    supporting = MediNestTypography.bodyMedium,
    fieldLabel = MediNestTypography.labelMedium,
    document = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
)

val LocalClinicalTypography = staticCompositionLocalOf { ClinicalTypography }

/** The brand font as Android typefaces, for Canvas text (charts) and printed PDFs. */
object BrandTypeface {
    @Volatile private var regular: android.graphics.Typeface? = null
    @Volatile private var bold: android.graphics.Typeface? = null
    fun regular(ctx: android.content.Context): android.graphics.Typeface =
        regular ?: (runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.instrument_sans_400) }.getOrNull() ?: android.graphics.Typeface.DEFAULT).also { regular = it }
    fun bold(ctx: android.content.Context): android.graphics.Typeface =
        bold ?: (runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.instrument_sans_700) }.getOrNull() ?: android.graphics.Typeface.DEFAULT_BOLD).also { bold = it }
}
