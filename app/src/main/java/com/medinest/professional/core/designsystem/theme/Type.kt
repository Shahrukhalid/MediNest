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
 * Plus Jakarta Sans (SIL OFL, bundled, latin subset) per the MediNest reference design.
 * Missing glyphs fall back to the system font. Medical values use tabular figures so columns align.
 */
private val Brand = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.Black),
)
private const val TABULAR = "tnum"

/**
 * Every Material slot is set so no text ever falls back to the system font: the whole app, charts and printed
 * documents use Plus Jakarta Sans.
 */
internal val MediNestTypography = Typography(
    displayLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.ExtraBold, fontSize = 52.sp, lineHeight = 58.sp, letterSpacing = (-1).sp, fontFeatureSettings = TABULAR),
    displayMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.ExtraBold, fontSize = 42.sp, lineHeight = 48.sp, letterSpacing = (-0.8).sp, fontFeatureSettings = TABULAR),
    headlineLarge = TextStyle(fontFamily = Brand, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
    displaySmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Brand, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Brand, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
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
    pageTitle = MediNestTypography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
    sectionHeading = MediNestTypography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp, letterSpacing = 0.sp),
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
        regular ?: (runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.plus_jakarta_sans_regular) }.getOrNull() ?: android.graphics.Typeface.DEFAULT).also { regular = it }
    fun bold(ctx: android.content.Context): android.graphics.Typeface =
        bold ?: (runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.plus_jakarta_sans_bold) }.getOrNull() ?: android.graphics.Typeface.DEFAULT_BOLD).also { bold = it }
}
