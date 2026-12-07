package com.medinest.professional.core.model

import java.io.InputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

enum class GrowthIndicator(val file: String, val label: String, val unit: String, val isMonthly: Boolean = false) {
    WEIGHT_FOR_AGE("wfa", "Weight-for-age (0–5y)", "kg"),
    LENGTH_HEIGHT_FOR_AGE("lhfa", "Length/height-for-age (0–5y)", "cm"),
    HEAD_CIRCUMFERENCE_FOR_AGE("hcfa", "Head circumference-for-age (0–5y)", "cm"),
    BMI_FOR_AGE_0_5("bmifa", "BMI-for-age (0–5y)", "kg/m²"),
    HEIGHT_FOR_AGE_5_19("hfa2007", "Height-for-age (5–19y)", "cm", isMonthly = true),
    BMI_FOR_AGE_5_19("bmi2007", "BMI-for-age (5–19y)", "kg/m²", isMonthly = true),
    WEIGHT_FOR_AGE_5_10("wfa2007", "Weight-for-age (5–10y)", "kg", isMonthly = true),
}

enum class LengthMethod { RECUMBENT, STANDING }

/** One LMS row of a WHO table. [kind] is L (recumbent length) or H (standing height) for lhfa, else "-". */
data class LmsRow(val day: Int, val l: Double, val m: Double, val s: Double, val kind: String)

data class GrowthAssessment(
    val indicator: GrowthIndicator,
    val zScore: Double,
    val percentile: Double,
    /** Value used for the calculation (length/height may be adjusted by ±0.7 cm per WHO). */
    val valueUsed: Double,
    val note: String?,
)

/**
 * WHO Child Growth Standards (2006) z-scores using the LMS method, as implemented by WHO Anthro:
 * - z = ((y/M)^L − 1) / (L·S)
 * - for weight-based indicators, |z| > 3 uses WHO's restricted application (distance between SD2 and SD3)
 * - length measured standing before 24 months gets +0.7 cm; recumbent length at 24 months or later gets −0.7 cm
 * Coverage is birth to 60 months (1856 days); outside this, or for unrecorded/intersex sex, nothing is calculated.
 * Percentiles come from the standard normal distribution of z. Ages are not corrected for prematurity.
 */
class WhoGrowth(private val tables: Map<Pair<GrowthIndicator, Sex>, List<LmsRow>>) {

    fun assess(
        indicator: GrowthIndicator,
        sex: Sex,
        ageDays: Long,
        value: Double,
        method: LengthMethod? = null,
        gestationalAgeWeeks: Int? = null,
    ): GrowthAssessment? {
        if (sex != Sex.FEMALE && sex != Sex.MALE) return null
        val (effectiveDays, pretermNote) = correctedAgeDays(ageDays, gestationalAgeWeeks)
        if (!inCoverage(indicator, effectiveDays)) return null
        var y = value
        val notes = mutableListOf<String>()
        pretermNote?.let { notes += it }
        if ((indicator == GrowthIndicator.LENGTH_HEIGHT_FOR_AGE || indicator == GrowthIndicator.BMI_FOR_AGE_0_5) && method != null) {
            if (indicator == GrowthIndicator.LENGTH_HEIGHT_FOR_AGE) {
                if (effectiveDays <= 730 && method == LengthMethod.STANDING) { y += 0.7; notes += "Standing height before 24 months: +0.7 cm (WHO)" }
                if (effectiveDays > 730 && method == LengthMethod.RECUMBENT) { y -= 0.7; notes += "Recumbent length from 24 months: −0.7 cm (WHO)" }
            }
        }
        val lms = lmsAt(indicator, sex, effectiveDays, method) ?: return null
        val restricted = indicator in setOf(
            GrowthIndicator.WEIGHT_FOR_AGE,
            GrowthIndicator.BMI_FOR_AGE_0_5,
            GrowthIndicator.WEIGHT_FOR_AGE_5_10,
            GrowthIndicator.BMI_FOR_AGE_5_19,
        )
        val z = zScore(lms, y, restricted = restricted)
        return GrowthAssessment(indicator, z, normalCdf(z) * 100, y, notes.joinToString("; ").ifBlank { null })
    }

    /** Value on the curve for a given z at an age, used to draw reference lines. */
    fun valueAt(indicator: GrowthIndicator, sex: Sex, ageDays: Long, z: Double): Double? {
        val r = lmsAt(indicator, sex, ageDays) ?: return null
        return lmsValue(r, z)
    }

    fun lmsAt(indicator: GrowthIndicator, sex: Sex, ageDays: Long, method: LengthMethod? = null): LmsRow? {
        val rows = tables[indicator to sex] ?: return null
        if (indicator.isMonthly) {
            val ageMonths = ageDays / DAYS_PER_MONTH
            val upperLimit = if (indicator == GrowthIndicator.WEIGHT_FOR_AGE_5_10) 121.0 else 229.0
            if (ageMonths < 60.0 || ageMonths >= upperLimit) return null
            val lowM = kotlin.math.floor(ageMonths).toInt()
            val uppM = lowM + 1
            val before = rows.firstOrNull { it.day == lowM } ?: return null
            val frac = ageMonths - lowM
            if (frac == 0.0) return before
            val after = rows.firstOrNull { it.day == uppM } ?: return before
            return LmsRow(ageMonths.toInt(), lerp(before.l, after.l, frac), lerp(before.m, after.m, frac), lerp(before.s, after.s, frac), "-")
        }
        val wantKind = when (indicator) {
            GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, GrowthIndicator.BMI_FOR_AGE_0_5 ->
                if (method != null && indicator == GrowthIndicator.BMI_FOR_AGE_0_5) (if (ageDays <= 730) "L" else "H")
                else if (ageDays <= 730) "L" else "H"
            else -> "-"
        }
        val candidates = rows.filter { it.kind == wantKind }
        val exact = candidates.firstOrNull { it.day.toLong() == ageDays }
        if (exact != null) return exact
        val before = candidates.lastOrNull { it.day < ageDays } ?: return null
        val after = candidates.firstOrNull { it.day > ageDays } ?: return null
        val t = (ageDays - before.day).toDouble() / (after.day - before.day)
        return LmsRow(ageDays.toInt(), lerp(before.l, after.l, t), lerp(before.m, after.m, t), lerp(before.s, after.s, t), wantKind)
    }

    companion object {
        const val MAX_DAY = 1856L
        /** Official WHO Head Circumference-for-Age and 0–5y BMI tables stop at 60 completed months (1826 days). */
        const val HCFA_MAX_DAY = 1826L
        const val MAX_DAY_19Y = 6939L // ~228 months * 30.4375
        const val MAX_DAY_WFA_2007 = 3682L // < 121 months * 30.4375
        const val DAYS_PER_MONTH = 30.4375
        const val SOURCE = "WHO Child Growth Standards (2006, 0–5y) & WHO Reference (2007, 5–19y), LMS method."

        fun inCoverage(indicator: GrowthIndicator, ageDays: Long): Boolean {
            if (ageDays < 0) return false
            return when (indicator) {
                GrowthIndicator.WEIGHT_FOR_AGE, GrowthIndicator.LENGTH_HEIGHT_FOR_AGE -> ageDays <= MAX_DAY
                GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE, GrowthIndicator.BMI_FOR_AGE_0_5 -> ageDays <= HCFA_MAX_DAY
                GrowthIndicator.HEIGHT_FOR_AGE_5_19, GrowthIndicator.BMI_FOR_AGE_5_19 -> {
                    val m = ageDays / DAYS_PER_MONTH
                    m >= 60.0 && m < 229.0
                }
                GrowthIndicator.WEIGHT_FOR_AGE_5_10 -> {
                    val m = ageDays / DAYS_PER_MONTH
                    m >= 60.0 && m < 121.0
                }
            }
        }

        /** WHO/AAP prematurity correction applies below 24 months (< 730 days) for birth < 37 completed weeks. */
        fun correctedAgeDays(chronologicalDays: Long, gestationalWeeks: Int?): Pair<Long, String?> {
            if (gestationalWeeks == null || gestationalWeeks !in 22..36 || chronologicalDays < 0L || chronologicalDays >= 730L) {
                return chronologicalDays to null
            }
            val corrected = (chronologicalDays - (40L - gestationalWeeks) * 7L).coerceAtLeast(0L)
            return corrected to "Prematurity-corrected ($gestationalWeeks wk gestation; ${corrected}d vs ${chronologicalDays}d)"
        }

        private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t

        fun lmsValue(r: LmsRow, z: Double): Double =
            if (abs(r.l) < 1e-9) r.m * exp(r.s * z) else r.m * (1 + r.l * r.s * z).pow(1 / r.l)

        fun zScore(r: LmsRow, y: Double, restricted: Boolean): Double {
            val z = if (abs(r.l) < 1e-9) ln(y / r.m) / r.s else ((y / r.m).pow(r.l) - 1) / (r.l * r.s)
            if (!restricted || abs(z) <= 3) return z
            return if (z > 3) {
                val sd3 = lmsValue(r, 3.0)
                3 + (y - sd3) / (sd3 - lmsValue(r, 2.0))
            } else {
                val sd3 = lmsValue(r, -3.0)
                -3 + (y - sd3) / (lmsValue(r, -2.0) - sd3)
            }
        }

        /** Standard normal CDF (Abramowitz & Stegun 7.1.26, |error| < 1.5e-7). */
        fun normalCdf(z: Double): Double {
            val x = abs(z) / sqrt(2.0)
            val t = 1 / (1 + 0.3275911 * x)
            val erf = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-x * x)
            return if (z >= 0) (1 + erf) / 2 else (1 - erf) / 2
        }

        fun parse(input: InputStream): List<LmsRow> = input.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("day") && !it.startsWith("month") }
            .map { line ->
                val p = line.split(',')
                LmsRow(p[0].trim().toInt(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble(), p[4].trim())
            }

        /** Loads all six bundled tables using [open] (e.g. AssetManager::open with "who/<file>"). */
        fun load(open: (String) -> InputStream): WhoGrowth = WhoGrowth(
            GrowthIndicator.entries.flatMap { ind ->
                listOf(Sex.MALE to "boys", Sex.FEMALE to "girls").map { (sex, s) -> (ind to sex) to open("who/${ind.file}_$s.csv").use { parse(it) } }
            }.toMap(),
        )
    }
}
