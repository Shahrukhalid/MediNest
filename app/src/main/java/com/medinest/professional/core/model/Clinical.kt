package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

enum class EncounterStatus { DRAFT, FINALIZED }
enum class DiagnosisCertainty { CONFIRMED, PROVISIONAL, DIFFERENTIAL }
enum class MeasurementSource { MANUAL, DEVICE, PATIENT_REPORTED }

/** Free-text clinical content of a consultation. Empty strings mean "not recorded". */
data class EncounterContent(
    val chiefComplaint: String = "",
    val symptoms: String = "",
    val symptomDuration: String = "",
    val relevantHistory: String = "",
    val examinationFindings: String = "",
    val assessment: String = "",
    val treatmentPlan: String = "",
    val followUpInstructions: String = "",
    val followUpDate: LocalDate? = null,
    val notes: String = "",
) {
    /** Field name → printable value, used for amendment diffs and the printed summary. */
    fun fields(): Map<String, String> = linkedMapOf(
        "chiefComplaint" to chiefComplaint,
        "symptoms" to symptoms,
        "symptomDuration" to symptomDuration,
        "relevantHistory" to relevantHistory,
        "examinationFindings" to examinationFindings,
        "assessment" to assessment,
        "treatmentPlan" to treatmentPlan,
        "followUpInstructions" to followUpInstructions,
        "followUpDate" to (followUpDate?.toString() ?: ""),
        "notes" to notes,
    )

    /** Fields whose values differ, as (field, old, new). */
    fun diff(updated: EncounterContent): List<Triple<String, String, String>> {
        val old = fields()
        return updated.fields().mapNotNull { (k, v) -> if (old[k] != v) Triple(k, old[k].orEmpty(), v) else null }
    }
}

data class Encounter(
    val id: String,
    val patientId: String,
    val doctorId: String,
    val doctorName: String?,
    val at: Instant,
    val status: EncounterStatus,
    val content: EncounterContent,
    val version: Int,
    val finalizedAt: Instant?,
)

data class Diagnosis(
    val id: String,
    val description: String,
    val code: String?,
    val certainty: DiagnosisCertainty,
    val isPrimary: Boolean,
    val enteredInError: Boolean,
)

data class Amendment(val field: String, val oldValue: String, val newValue: String, val reason: String, val at: Instant, val byName: String?)

enum class VitalType(val unit: String, val hasSecondValue: Boolean = false) {
    BLOOD_PRESSURE("mmHg", hasSecondValue = true),
    HEART_RATE("bpm"),
    RESPIRATORY_RATE("breaths/min"),
    TEMPERATURE("°C"),
    OXYGEN_SATURATION("%"),
    WEIGHT("kg"),
    HEIGHT("cm"),
}

data class VitalReading(
    val id: String,
    val type: VitalType,
    val value: Double,
    val value2: Double?,
    val measuredAt: Instant,
    val source: MeasurementSource,
    val recordedByName: String?,
    val encounterId: String?,
    val notes: String?,
) {
    val display: String get() = if (value2 != null) "${fmt(value)}/${fmt(value2)}" else fmt(value)
}

internal fun fmt(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, v)

data class VitalInput(
    val type: VitalType,
    val value: String,
    val value2: String = "",
    val source: MeasurementSource = MeasurementSource.MANUAL,
    val notes: String = "",
)

/**
 * Plausibility limits catch typing errors (e.g. 1200 bpm); they are not clinical reference ranges.
 * A value outside these limits is rejected; anything inside is stored exactly as entered.
 */
object VitalValidation {
    private val LIMITS: Map<VitalType, ClosedFloatingPointRange<Double>> = mapOf(
        VitalType.BLOOD_PRESSURE to 40.0..300.0,
        VitalType.HEART_RATE to 20.0..300.0,
        VitalType.RESPIRATORY_RATE to 4.0..100.0,
        VitalType.TEMPERATURE to 25.0..45.0,
        VitalType.OXYGEN_SATURATION to 50.0..100.0,
        VitalType.WEIGHT to 0.3..500.0,
        VitalType.HEIGHT to 20.0..260.0,
    )
    private val DIASTOLIC = 20.0..200.0

    fun parse(input: VitalInput): Pair<Double, Double?> {
        val v = input.value.trim().replace(',', '.').toDoubleOrNull()
            ?: throw ValidationException("value", "Enter a number")
        if (v !in LIMITS.getValue(input.type)) throw ValidationException("value", "Value is outside the plausible range; check for a typo")
        if (!input.type.hasSecondValue) return v to null
        val d = input.value2.trim().replace(',', '.').toDoubleOrNull()
            ?: throw ValidationException("value2", "Enter the diastolic value")
        if (d !in DIASTOLIC || d >= v) throw ValidationException("value2", "Diastolic must be lower than systolic and plausible")
        return v to d
    }
}

enum class RangeStatus { WITHIN, BELOW, ABOVE, NOT_ASSESSED }

/**
 * Typical adult resting reference ranges, used only as a visual cue for clinician review, never as a diagnosis.
 * Patients under 18 are NOT assessed: adult ranges must never be applied to children (spec Part 9);
 * age-specific pediatric references arrive with the pediatric module.
 */
object VitalReference {
    const val SOURCE = "Typical adult resting ranges (general clinical references); not age-, condition- or altitude-specific."

    fun assess(type: VitalType, value: Double, value2: Double?, ageYears: Int): RangeStatus {
        if (ageYears < 18) return RangeStatus.NOT_ASSESSED
        return when (type) {
            VitalType.BLOOD_PRESSURE -> when {
                value >= 140 || (value2 ?: 0.0) >= 90 -> RangeStatus.ABOVE
                value < 90 || (value2 ?: 99.0) < 60 -> RangeStatus.BELOW
                else -> RangeStatus.WITHIN
            }
            VitalType.HEART_RATE -> band(value, 60.0, 100.0)
            VitalType.RESPIRATORY_RATE -> band(value, 12.0, 20.0)
            VitalType.TEMPERATURE -> band(value, 36.0, 37.9)
            VitalType.OXYGEN_SATURATION -> if (value < 95) RangeStatus.BELOW else RangeStatus.WITHIN
            VitalType.WEIGHT, VitalType.HEIGHT -> RangeStatus.NOT_ASSESSED
        }
    }

    private fun band(v: Double, lo: Double, hi: Double) = when {
        v < lo -> RangeStatus.BELOW
        v > hi -> RangeStatus.ABOVE
        else -> RangeStatus.WITHIN
    }
}

data class PediatricVitalCue(
    val status: RangeStatus,
    val bandDescription: String,
    val source: String,
)

/**
 * Age-specific pediatric resting reference cues for HR, RR, Temp and SpO2 (< 18 years).
 * Screening aid only; pediatric blood pressure depends on age, sex, and height percentile (unassessed here).
 * Sources: Kleinman et al. / AHA PALS resting pediatric ranges; Fleming S et al., Lancet 2011;377:1011-18.
 */
object PediatricVitalReference {
    const val SOURCE = "AHA PALS & Fleming et al. (Lancet 2011) awake resting pediatric ranges — screening cue only."

    fun assess(type: VitalType, value: Double, ageMonths: Int): PediatricVitalCue {
        if (ageMonths >= 18 * 12) {
            return PediatricVitalCue(VitalReference.assess(type, value, null, ageMonths / 12), "Adult range", VitalReference.SOURCE)
        }
        val (hrBand, rrBand, label) = when {
            ageMonths < 1 -> Triple(100.0..180.0, 30.0..60.0, "Newborn (<1 mo)")
            ageMonths < 12 -> Triple(100.0..160.0, 30.0..60.0, "Infant (1–11 mo)")
            ageMonths < 36 -> Triple(90.0..150.0, 24.0..40.0, "Toddler (1–2 y)")
            ageMonths < 72 -> Triple(80.0..140.0, 22.0..34.0, "Preschool (3–5 y)")
            ageMonths < 156 -> Triple(70.0..120.0, 18.0..30.0, "School-age (6–12 y)")
            else -> Triple(60.0..100.0, 12.0..18.0, "Adolescent (13–17 y)")
        }
        fun eval(r: ClosedFloatingPointRange<Double>) = when {
            value < r.start -> RangeStatus.BELOW
            value > r.endInclusive -> RangeStatus.ABOVE
            else -> RangeStatus.WITHIN
        }
        return when (type) {
            VitalType.HEART_RATE -> PediatricVitalCue(eval(hrBand), "$label: ${hrBand.start.toInt()}–${hrBand.endInclusive.toInt()} bpm", SOURCE)
            VitalType.RESPIRATORY_RATE -> PediatricVitalCue(eval(rrBand), "$label: ${rrBand.start.toInt()}–${rrBand.endInclusive.toInt()} /min", SOURCE)
            VitalType.TEMPERATURE -> PediatricVitalCue(eval(36.0..37.9), "$label: 36.0–37.9 °C", SOURCE)
            VitalType.OXYGEN_SATURATION -> PediatricVitalCue(if (value < 95.0) RangeStatus.BELOW else RangeStatus.WITHIN, "$label: >= 95%", SOURCE)
            VitalType.BLOOD_PRESSURE -> PediatricVitalCue(RangeStatus.NOT_ASSESSED, "Pediatric BP requires sex/height percentile table", SOURCE)
            VitalType.WEIGHT, VitalType.HEIGHT -> PediatricVitalCue(RangeStatus.NOT_ASSESSED, "Assess in WHO Pediatrics growth", WhoGrowth.SOURCE)
        }
    }
}

/** BMI = kg / m². Adult WHO categories only; children need BMI-for-age percentiles (pediatric module). */
object Bmi {
    fun compute(weightKg: Double, heightCm: Double): Double = ((weightKg / ((heightCm / 100) * (heightCm / 100))) * 10).roundToInt() / 10.0

    fun adultCategory(bmi: Double, ageYears: Int): String? = if (ageYears < 18) null else when {
        bmi < 18.5 -> "Underweight"
        bmi < 25 -> "Normal range"
        bmi < 30 -> "Overweight"
        else -> "Obesity"
    }
}
