package com.medinest.professional.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

enum class EntrySource(val label: String) {
    CLINICIAN("Clinician"),
    CAREGIVER("Caregiver"),
    PATIENT_REPORTED("Patient-reported"),
}

enum class FeedType(val label: String) { BREAST("Breastfeeding"), EXPRESSED_BREAST_MILK("Expressed breast milk"), FORMULA("Formula"), SOLIDS("Solids"), WATER("Water"), OTHER("Other") }
enum class BreastSide { LEFT, RIGHT, BOTH }
enum class SleepKind(val label: String) { NAP("Nap"), NIGHT("Night sleep"), WAKE_PERIOD("Wake period") }
enum class SleepQuality(val label: String) { RESTFUL("Restful"), FAIR("Fair"), RESTLESS("Restless") }
enum class DigestionEvent(val label: String) { STOOL("Stool"), WET_DIAPER("Wet diaper"), VOMITING("Vomiting"), GAS("Gas"), CONSTIPATION("Constipation"), DIARRHEA("Diarrhea") }
enum class StoolConsistency { WATERY, LOOSE, SOFT, FORMED, HARD }
enum class VaccineStatus { GIVEN, DUE, MISSED, DECLINED }
enum class MilestoneDomain(val label: String) { GROSS_MOTOR("Gross motor"), FINE_MOTOR("Fine motor"), LANGUAGE("Language"), SOCIAL("Social / emotional"), COGNITIVE("Cognitive") }

data class FeedingLog(
    val id: String,
    val at: Instant,
    val type: FeedType,
    val side: BreastSide?,
    val durationMin: Int?,
    val quantityMl: Double?,
    val notes: String?,
    val foodItem: String? = null,
    val quantityUnit: String? = null,
    val source: EntrySource = EntrySource.CLINICIAN,
)

data class SleepLog(
    val id: String,
    val start: Instant,
    val end: Instant,
    val kind: SleepKind,
    val notes: String?,
    val wakeCount: Int? = null,
    val quality: SleepQuality? = null,
    val source: EntrySource = EntrySource.CLINICIAN,
) {
    val minutes: Long get() = Duration.between(start, end).toMinutes()
}

data class ActiveSleepTimer(
    val patientId: String,
    val kind: SleepKind,
    val startedAt: Instant,
    val source: EntrySource,
    val notes: String?,
)

data class DigestionLog(val id: String, val at: Instant, val event: DigestionEvent, val consistency: StoolConsistency?, val color: String?, val notes: String?)
data class Vaccination(val id: String, val vaccine: String, val dose: String?, val status: VaccineStatus, val givenOn: LocalDate?, val dueOn: LocalDate?, val lot: String?, val site: String?, val notes: String?)
data class Milestone(val id: String, val domain: MilestoneDomain, val description: String, val achievedOn: LocalDate?, val notes: String?)

data class GrowthPoint(
    val id: String,
    val measuredOn: LocalDate,
    val ageDays: Long,
    val weightKg: Double?,
    val lengthCm: Double?,
    val lengthMethod: LengthMethod?,
    val headCm: Double?,
    val byName: String?,
    /** Empty when the child is outside 0–5 years or sex is not recorded as female/male. */
    val assessments: Map<GrowthIndicator, GrowthAssessment>,
)

data class GrowthInput(
    val measuredOn: LocalDate,
    val weightKg: String = "",
    val lengthCm: String = "",
    val lengthMethod: LengthMethod = LengthMethod.RECUMBENT,
    val headCm: String = "",
    val notes: String = "",
)

/** Summaries calculated by application code from recorded logs only. */
object PediatricStats {
    data class Feeding24h(val count: Int, val totalMl: Double, val breastMinutes: Int, val solidsCount: Int = 0)
    data class Sleep24h(val totalMinutes: Long, val dayMinutes: Long, val nightMinutes: Long, val wakeEvents: Int)
    data class Digestion24h(val counts: Map<DigestionEvent, Int>)

    fun feeding24h(logs: List<FeedingLog>, now: Instant): Feeding24h {
        val recent = logs.filter { !it.at.isBefore(now.minus(Duration.ofHours(24))) && !it.at.isAfter(now) }
        return Feeding24h(
            count = recent.size,
            totalMl = recent.sumOf { it.quantityMl ?: 0.0 },
            breastMinutes = recent.sumOf { it.durationMin ?: 0 },
            solidsCount = recent.count { it.type == FeedType.SOLIDS },
        )
    }

    /** Minutes of sleep overlapping the 24 hours before [now] (sessions crossing the boundary count partially). */
    fun sleepMinutes24h(logs: List<SleepLog>, now: Instant): Long {
        val from = now.minus(Duration.ofHours(24))
        return logs.filter { it.kind != SleepKind.WAKE_PERIOD }.sumOf { s ->
            val a = maxOf(s.start, from)
            val b = minOf(s.end, now)
            if (b.isAfter(a)) Duration.between(a, b).toMinutes() else 0L
        }
    }

    fun sleepSummary24h(logs: List<SleepLog>, now: Instant): Sleep24h {
        val from = now.minus(Duration.ofHours(24))
        fun overlap(s: SleepLog): Long {
            val a = maxOf(s.start, from)
            val b = minOf(s.end, now)
            return if (b.isAfter(a)) Duration.between(a, b).toMinutes() else 0L
        }
        val day = logs.filter { it.kind == SleepKind.NAP }.sumOf(::overlap)
        val night = logs.filter { it.kind == SleepKind.NIGHT }.sumOf(::overlap)
        val wakes = logs.count { it.kind == SleepKind.WAKE_PERIOD && !it.start.isBefore(from) && !it.start.isAfter(now) } +
            logs.filter { it.kind == SleepKind.NIGHT && !it.start.isBefore(from) && !it.start.isAfter(now) }.sumOf { it.wakeCount ?: 0 }
        return Sleep24h(day + night, day, night, wakes)
    }

    fun digestion24h(logs: List<DigestionLog>, now: Instant): Digestion24h =
        Digestion24h(logs.filter { !it.at.isBefore(now.minus(Duration.ofHours(24))) }.groupingBy { it.event }.eachCount())
}

/**
 * Pakistan's Expanded Programme on Immunization (EPI) routine schedule for children, birth to 15 months.
 * Source: national EPI schedule as tabled in Hasan et al., Am J Trop Med Hyg 2023 (PMC9935567), and WHO EMRO Pakistan EPI.
 * The family confirms each dose with their vaccinator; this only sets due dates and reminders.
 */
object EpiSchedulePakistan {
    data class Dose(val vaccine: String, val dose: String, val ageDays: Long)

    private const val W = 7L
    val doses: List<Dose> = listOf(
        Dose("BCG", "Birth", 0), Dose("OPV", "0", 0), Dose("Hepatitis B", "Birth", 0),
        Dose("OPV", "1", 6 * W), Dose("Pentavalent", "1", 6 * W), Dose("PCV", "1", 6 * W), Dose("Rotavirus", "1", 6 * W),
        Dose("OPV", "2", 10 * W), Dose("Pentavalent", "2", 10 * W), Dose("PCV", "2", 10 * W), Dose("Rotavirus", "2", 10 * W),
        Dose("OPV", "3", 14 * W), Dose("Pentavalent", "3", 14 * W), Dose("PCV", "3", 14 * W), Dose("IPV", "1", 14 * W),
        Dose("Measles (MR)", "1", 274), Dose("IPV", "2", 274), Dose("Typhoid conjugate (TCV)", "1", 274),
        Dose("Measles (MR)", "2", 456),
    )

    /** Doses not yet recorded (by vaccine and dose), with their due dates from [dob]. */
    fun missing(dob: java.time.LocalDate, recorded: List<Pair<String, String?>>): List<Pair<Dose, java.time.LocalDate>> {
        val have = recorded.map { (v, d) -> v.trim().lowercase() to d?.trim()?.lowercase() }.toSet()
        return doses.filter { (it.vaccine.lowercase() to it.dose.lowercase()) !in have }.map { it to dob.plusDays(it.ageDays) }
    }

    /** Reminder points before a due date: a week, a day, and the day itself. */
    val REMIND_DAYS_BEFORE = listOf(7L, 1L, 0L)
}
