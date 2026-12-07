package com.medinest.professional.core.model

import java.io.InputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

enum class GrowthIndicator(val file: String, val label: String, val unit: String) {
    WEIGHT_FOR_AGE("wfa", "Weight-for-age", "kg"),
    LENGTH_HEIGHT_FOR_AGE("lhfa", "Length/height-for-age", "cm"),
    HEAD_CIRCUMFERENCE_FOR_AGE("hcfa", "Head circumference-for-age", "cm"),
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

    fun assess(indicator: GrowthIndicator, sex: Sex, ageDays: Long, value: Double, method: LengthMethod? = null): GrowthAssessment? {
        if (sex != Sex.FEMALE && sex != Sex.MALE) return null
        val maxDay = if (indicator == GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE) HCFA_MAX_DAY else MAX_DAY
        if (ageDays < 0 || ageDays > maxDay) return null
        var y = value
        var note: String? = null
        if (indicator == GrowthIndicator.LENGTH_HEIGHT_FOR_AGE && method != null) {
            if (ageDays <= 730 && method == LengthMethod.STANDING) { y += 0.7; note = "Standing height before 24 months: +0.7 cm (WHO)" }
            if (ageDays > 730 && method == LengthMethod.RECUMBENT) { y -= 0.7; note = "Recumbent length from 24 months: −0.7 cm (WHO)" }
        }
        val lms = lmsAt(indicator, sex, ageDays) ?: return null
        val z = zScore(lms, y, restricted = indicator == GrowthIndicator.WEIGHT_FOR_AGE)
        return GrowthAssessment(indicator, z, normalCdf(z) * 100, y, note)
    }

    /** Value on the curve for a given z at an age, used to draw reference lines. */
    fun valueAt(indicator: GrowthIndicator, sex: Sex, ageDays: Long, z: Double): Double? {
        val r = lmsAt(indicator, sex, ageDays) ?: return null
        return lmsValue(r, z)
    }

    fun lmsAt(indicator: GrowthIndicator, sex: Sex, ageDays: Long): LmsRow? {
        val rows = tables[indicator to sex] ?: return null
        val wantKind = if (indicator == GrowthIndicator.LENGTH_HEIGHT_FOR_AGE) (if (ageDays <= 730) "L" else "H") else "-"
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
        /** Official WHO Head Circumference-for-Age table stops at 60 completed months (1826 days). */
        const val HCFA_MAX_DAY = 1826L
        const val SOURCE = "WHO Child Growth Standards (2006), LMS method (birth–5 years). Not corrected for prematurity."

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
            .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("day") }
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
