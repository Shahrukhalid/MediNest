package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

enum class Sex { FEMALE, MALE, INTERSEX, UNKNOWN }

enum class BloodGroup(val label: String) {
    A_POS("A+"), A_NEG("A−"), B_POS("B+"), B_NEG("B−"), AB_POS("AB+"), AB_NEG("AB−"), O_POS("O+"), O_NEG("O−")
}

enum class AllergySeverity { MILD, MODERATE, SEVERE, UNKNOWN }
enum class ConditionStatus { ACTIVE, RESOLVED }
enum class ConsentType { DATA_PROCESSING, AI_SHARING, MATERNAL_HEALTH_TRACKING, MENTAL_WELLNESS_TRACKING }

data class Patient(
    val id: String,
    val number: Long,
    val fullName: String,
    val dateOfBirth: LocalDate,
    val sex: Sex,
    val phone: String?,
    val email: String?,
    val address: String?,
    val bloodGroup: BloodGroup?,
    val responsibleStaffId: String?,
    val notes: String?,
    val registeredAt: Instant,
    val gestationalAgeWeeks: Int? = null,
) {
    val displayId: String get() = formatPatientNumber(number)
}

data class PatientSummary(val patient: Patient, val activeAllergyCount: Int)

data class EmergencyContact(val id: String?, val name: String, val relationship: String?, val phone: String?)
data class Allergy(val id: String, val substance: String, val reaction: String?, val severity: AllergySeverity, val recordedAt: Instant)
data class MedicalCondition(val id: String, val name: String, val status: ConditionStatus, val notes: String?, val recordedAt: Instant)
data class TimelineEntry(val action: String, val at: Instant, val actorName: String?)
data class DoctorOption(val id: String, val name: String)

/** Input for registering or editing a patient. Raw strings are validated by the repository. */
data class PatientDraft(
    val fullName: String = "",
    val dateOfBirth: LocalDate? = null,
    val sex: Sex = Sex.UNKNOWN,
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val bloodGroup: BloodGroup? = null,
    val responsibleStaffId: String? = null,
    val notes: String = "",
    val emergencyContact: EmergencyContact? = null,
    val gestationalAgeWeeks: Int? = null,
)

/** [restricted]: the user may not open this record, so only its ID is shown. */
data class DuplicateCandidate(val summary: PatientSummary, val reasons: List<DuplicateReason>, val restricted: Boolean)
enum class DuplicateReason { SAME_NAME_AND_DOB, SIMILAR_NAME_AND_DOB, SAME_PHONE, SAME_NAME }

sealed interface RegistrationResult {
    data class Created(val patient: Patient) : RegistrationResult
    /** Nothing was saved. The user must review and explicitly confirm before registering. */
    data class PossibleDuplicates(val candidates: List<DuplicateCandidate>) : RegistrationResult
}

enum class AgeGroup { CHILD, ADULT }
enum class PatientSort { NAME, NEWEST, NUMBER }

data class PatientFilter(
    val query: String = "",
    val sex: Sex? = null,
    val ageGroup: AgeGroup? = null,
    val responsibleStaffId: String? = null,
    val sort: PatientSort = PatientSort.NAME,
)

fun formatPatientNumber(n: Long) = "MN-" + n.toString().padStart(6, '0')

/** Parses "MN-000123", "mn123" or "123" into a patient number. */
fun parsePatientNumber(q: String): Long? =
    Regex("^(?:mn-?)?0*(\\d{1,12})$", RegexOption.IGNORE_CASE).find(q.trim())?.groupValues?.get(1)?.toLongOrNull()

/** Exact calendar age. Pediatric ages use days or months so they are never rounded to "0 years". */
object PatientAge {
    fun describe(dob: LocalDate, today: LocalDate): String {
        if (dob.isAfter(today)) return "—"
        val p = Period.between(dob, today)
        val totalMonths = p.toTotalMonths()
        return when {
            totalMonths < 1 -> ChronoUnit.DAYS.between(dob, today).let { "$it day${if (it == 1L) "" else "s"}" }
            totalMonths < 24 -> "$totalMonths month${if (totalMonths == 1L) "" else "s"}"
            p.years < 5 && p.months > 0 -> "${p.years} y ${p.months} m"
            else -> "${p.years} years"
        }
    }

    fun years(dob: LocalDate, today: LocalDate): Int = Period.between(dob, today).years

    fun isChild(dob: LocalDate, today: LocalDate) = years(dob, today) < 18
}

object NameMatching {
    /** Lowercase, accents and punctuation removed, single spaces: used for search and duplicate checks. */
    fun normalize(name: String): String =
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun phoneDigits(phone: String?): String? = phone?.filter { it.isDigit() }?.takeLast(10)?.takeIf { it.length >= 6 }

    /** Edit distance ≤ 2, or same name tokens in a different order. */
    fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.split(' ').sorted() == b.split(' ').sorted()) return true
        return levenshtein(a, b) <= 2
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }
}
