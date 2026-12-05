package com.medinest.professional.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

enum class FeedType(val label: String) { BREAST("Breastfeeding"), EXPRESSED_BREAST_MILK("Expressed breast milk"), FORMULA("Formula"), SOLIDS("Solids"), WATER("Water"), OTHER("Other") }
enum class BreastSide { LEFT, RIGHT, BOTH }
enum class SleepKind { NAP, NIGHT }
enum class DigestionEvent(val label: String) { STOOL("Stool"), WET_DIAPER("Wet diaper"), VOMITING("Vomiting"), GAS("Gas"), CONSTIPATION("Constipation"), DIARRHEA("Diarrhea") }
enum class StoolConsistency { WATERY, LOOSE, SOFT, FORMED, HARD }
enum class VaccineStatus { GIVEN, DUE, MISSED, DECLINED }
enum class MilestoneDomain(val label: String) { GROSS_MOTOR("Gross motor"), FINE_MOTOR("Fine motor"), LANGUAGE("Language"), SOCIAL("Social / emotional"), COGNITIVE("Cognitive") }

data class FeedingLog(val id: String, val at: Instant, val type: FeedType, val side: BreastSide?, val durationMin: Int?, val quantityMl: Double?, val notes: String?)
data class SleepLog(val id: String, val start: Instant, val end: Instant, val kind: SleepKind, val notes: String?) {
    val minutes: Long get() = Duration.between(start, end).toMinutes()
}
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
    data class Feeding24h(val count: Int, val totalMl: Double, val breastMinutes: Int)
    data class Digestion24h(val counts: Map<DigestionEvent, Int>)

    fun feeding24h(logs: List<FeedingLog>, now: Instant): Feeding24h {
        val recent = logs.filter { !it.at.isBefore(now.minus(Duration.ofHours(24))) && !it.at.isAfter(now) }
        return Feeding24h(recent.size, recent.sumOf { it.quantityMl ?: 0.0 }, recent.sumOf { it.durationMin ?: 0 })
    }

    /** Minutes of sleep overlapping the 24 hours before [now] (sessions crossing the boundary count partially). */
    fun sleepMinutes24h(logs: List<SleepLog>, now: Instant): Long {
        val from = now.minus(Duration.ofHours(24))
        return logs.sumOf { s ->
            val a = maxOf(s.start, from)
            val b = minOf(s.end, now)
            if (b.isAfter(a)) Duration.between(a, b).toMinutes() else 0L
        }
    }

    fun digestion24h(logs: List<DigestionLog>, now: Instant): Digestion24h =
        Digestion24h(logs.filter { !it.at.isBefore(now.minus(Duration.ofHours(24))) }.groupingBy { it.event }.eachCount())
}
