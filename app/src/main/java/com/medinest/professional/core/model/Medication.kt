package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate

enum class PrescriptionStatus { DRAFT, ISSUED, CANCELLED }
enum class MedicationStatus { ACTIVE, STOPPED, COMPLETED }
enum class MedicationSource { PRESCRIBED_HERE, EXTERNAL, PATIENT_REPORTED }

val ROUTES = listOf("Oral", "Sublingual", "Topical", "Inhaled", "IV", "IM", "SC", "Rectal", "Ophthalmic", "Otic", "Nasal", "Other")
val FREQUENCIES = listOf("Once daily", "Twice daily", "Three times daily", "Four times daily", "Every 8 hours", "At night", "As needed", "Single dose")

data class CatalogMedicine(val id: String, val name: String, val activeIngredient: String, val strength: String?, val form: String?, val defaultRoute: String?)

data class PrescriptionItemInput(
    val medicationId: String? = null,
    val medicineName: String = "",
    val activeIngredient: String = "",
    val strength: String = "",
    val dosage: String = "",
    val route: String = "Oral",
    val frequency: String = "",
    val duration: String = "",
    val quantity: String = "",
    val instructions: String = "",
)

data class PrescriptionItem(
    val id: String,
    val input: PrescriptionItemInput,
    val warnings: List<SafetyWarning>,
    val overrideReason: String?,
)

data class Prescription(
    val id: String,
    val patientId: String,
    val encounterId: String?,
    val prescriberId: String,
    val prescriberName: String?,
    val status: PrescriptionStatus,
    val createdAt: Instant,
    val issuedAt: Instant?,
    val pharmacyNotes: String?,
    val cancelReason: String?,
    val itemCount: Int,
)

data class PatientMedication(
    val id: String,
    val medicineName: String,
    val activeIngredient: String,
    val strength: String?,
    val dosage: String?,
    val route: String?,
    val frequency: String?,
    val status: MedicationStatus,
    val source: MedicationSource,
    val startedOn: LocalDate?,
    val stoppedOn: LocalDate?,
    val stopReason: String?,
    val lastReviewedAt: Instant?,
    val remainingDoses: Int? = null,
    val refillThreshold: Int? = null,
    val refillAlertEnabled: Boolean = false,
    val lastRefilledAt: Instant? = null,
) {
    val needsRefill: Boolean
        get() = status == MedicationStatus.ACTIVE && refillAlertEnabled && remainingDoses != null &&
            refillThreshold != null && remainingDoses <= refillThreshold
}

enum class WarningKind { ALLERGY_DIRECT, ALLERGY_CLASS, ALLERGY_CROSS_REACTIVITY, DUPLICATE_THERAPY }

data class SafetyWarning(val kind: WarningKind, val trigger: String, val detail: String)

/**
 * Name-based safety checks against the patient's recorded allergies and active medications.
 * This is a prompt for clinician review, not a substitute for a pharmacological database:
 * a missing warning never means a medicine is safe, and every warning can be overridden with a reason.
 */
object MedicationSafety {
    const val DISCLAIMER = "Name-based check against recorded allergies and current medicines only. It does not cover interactions, " +
        "doses or contraindications, and the absence of a warning does not mean a medicine is safe."

    private val CLASSES: Map<String, List<String>> = mapOf(
        "penicillins" to listOf("penicillin", "amoxicillin", "ampicillin", "flucloxacillin", "cloxacillin", "dicloxacillin", "piperacillin", "amoxiclav", "co amoxiclav"),
        "cephalosporins" to listOf("cefalexin", "cephalexin", "cefuroxime", "ceftriaxone", "cefixime", "cefadroxil", "cefotaxime", "cefazolin", "cefaclor", "cefpodoxime"),
        "sulfonamide antibiotics" to listOf("sulfa", "sulpha", "sulfamethoxazole", "co trimoxazole", "cotrimoxazole", "sulfadiazine", "sulfasalazine"),
        "nsaids" to listOf("ibuprofen", "diclofenac", "naproxen", "mefenamic acid", "aspirin", "acetylsalicylic acid", "ketorolac", "indomethacin", "piroxicam", "meloxicam", "celecoxib", "etoricoxib"),
        "macrolides" to listOf("erythromycin", "azithromycin", "clarithromycin"),
        "fluoroquinolones" to listOf("ciprofloxacin", "levofloxacin", "moxifloxacin", "ofloxacin"),
        "tetracyclines" to listOf("doxycycline", "tetracycline", "minocycline"),
        "opioids" to listOf("morphine", "codeine", "tramadol", "oxycodone", "hydromorphone", "fentanyl", "pethidine"),
    )

    /** Partial cross-reactivity pairs: flagged separately so they are not presented as certain. */
    private val CROSS = setOf("penicillins" to "cephalosporins", "cephalosporins" to "penicillins")

    private fun n(s: String) = NameMatching.normalize(s)

    /** Drug classes a medicine name or ingredient belongs to (penicillins, NSAIDs, ...). */
    fun classesFor(text: String): Set<String> = classesOf(text)

    private fun classesOf(text: String): Set<String> {
        val t = n(text)
        if (t.isEmpty()) return emptySet()
        return CLASSES.filter { (cls, members) -> t.contains(n(cls).removeSuffix("s")) || members.any { t.contains(it) } }.keys
    }

    private fun directMatch(allergy: String, medicine: String): Boolean {
        val a = n(allergy)
        val m = n(medicine)
        if (a.length < 4 || m.isEmpty()) return false
        return m.contains(a) || (m.length >= 4 && a.contains(m))
    }

    fun check(item: PrescriptionItemInput, allergies: List<String>, activeIngredients: List<String>): List<SafetyWarning> {
        val text = "${item.medicineName} ${item.activeIngredient}"
        val medClasses = classesOf(text)
        val out = mutableListOf<SafetyWarning>()
        allergies.distinct().forEach { allergy ->
            if (directMatch(allergy, item.activeIngredient) || directMatch(allergy, item.medicineName)) {
                out += SafetyWarning(WarningKind.ALLERGY_DIRECT, allergy, "Recorded allergy: $allergy")
                return@forEach
            }
            val allergyClasses = classesOf(allergy)
            val same = allergyClasses.intersect(medClasses)
            if (same.isNotEmpty()) {
                out += SafetyWarning(WarningKind.ALLERGY_CLASS, allergy, "Same drug class as recorded allergy ($allergy): ${same.joinToString()}")
                return@forEach
            }
            val cross = allergyClasses.flatMap { a -> medClasses.filter { m -> (a to m) in CROSS } }
            if (cross.isNotEmpty()) {
                out += SafetyWarning(WarningKind.ALLERGY_CROSS_REACTIVITY, allergy, "Possible cross-reactivity with recorded allergy ($allergy)")
            }
        }
        val ingredient = n(item.activeIngredient)
        if (ingredient.isNotEmpty() && activeIngredients.any { n(it) == ingredient }) {
            out += SafetyWarning(WarningKind.DUPLICATE_THERAPY, item.activeIngredient, "Patient already has an active medicine with ${item.activeIngredient}")
        }
        return out
    }
}

/**
 * "Can I take this?" for families: the same name-based checks, plus a second medicine of the same type (for example
 * two painkillers of the NSAID kind). It can only raise concerns; it never says a medicine is safe.
 */
object CanITake {
    data class Current(val name: String, val ingredient: String)
    data class Result(val warnings: List<String>, val pregnant: Boolean)

    fun check(name: String, ingredient: String, allergies: List<String>, current: List<Current>, pregnant: Boolean): Result {
        val item = PrescriptionItemInput(medicineName = name, activeIngredient = ingredient.ifBlank { name })
        val out = MedicationSafety.check(item, allergies, current.map { it.ingredient }).map { w ->
            when (w.kind) {
                WarningKind.ALLERGY_DIRECT -> "Allergy recorded to ${w.trigger}. Do not take it without asking a doctor."
                WarningKind.ALLERGY_CLASS -> "It is the same type of medicine as a recorded allergy (${w.trigger})."
                WarningKind.ALLERGY_CROSS_REACTIVITY -> "It may cause a reaction in people allergic to ${w.trigger}."
                WarningKind.DUPLICATE_THERAPY -> "Already taking a medicine with ${w.trigger}: taking both can mean a double dose."
            }
        }.toMutableList()
        val newClasses = MedicationSafety.classesFor("$name $ingredient")
        current.forEach { c ->
            val same = MedicationSafety.classesFor("${c.name} ${c.ingredient}").intersect(newClasses)
            if (same.isNotEmpty() && out.none { it.contains(c.ingredient, ignoreCase = true) })
                out += "${c.name} is the same type of medicine (${same.joinToString()}). Taking both adds up the effects."
        }
        return Result(out, pregnant)
    }
}

/** How long a medicine's supply lasts, from the doses left and how many the reminders schedule per day. */
object SupplyForecast {
    /** Countdown reminders go out once at each of these points. */
    val ALERT_DAYS = listOf(7, 3, 1)

    /** Average doses per day for a reminder: daily = times per day; weekly = times x days / 7; every N days = times / N. */
    fun dosesPerDay(times: Int, scheduleType: String, daysOfWeek: Int, intervalDays: Int?): Double = when (scheduleType) {
        "WEEKDAYS" -> times * daysOfWeek.coerceAtLeast(1) / 7.0
        "INTERVAL_DAYS" -> times / (intervalDays ?: 1).coerceAtLeast(1).toDouble()
        else -> times.toDouble()
    }

    /** Whole days of supply left, or null when nothing is scheduled. */
    fun daysLeft(remaining: Int, perDay: Double): Int? = if (perDay <= 0.0) null else kotlin.math.floor(remaining / perDay).toInt()

    /** The countdown point to announce now, if [days] has reached one that was not announced yet ([lastAlerted]). */
    fun alertDue(days: Int, lastAlerted: Int?): Int? = ALERT_DAYS.filter { days <= it }.minOrNull()?.takeIf { lastAlerted == null || it < lastAlerted }
}
