package com.medinest.professional.core.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class Granularity { RAW, DAY, WEEK, MONTH }

enum class RangePreset(val days: Long?) { D7(7), D30(30), D90(90), Y1(365), ALL(null), CUSTOM(null) }

data class DataPoint(val at: Instant, val value: Double, val label: String? = null)

/** One plotted line. [source] names where the numbers come from (shown in legends and exports). */
data class Series(val name: String, val unit: String, val points: List<DataPoint>, val source: String)

data class SeriesStats(
    val count: Int,
    val min: Double,
    val max: Double,
    val mean: Double,
    val first: DataPoint,
    val last: DataPoint,
) {
    val change: Double get() = last.value - first.value
}

data class CountBucket(val start: LocalDate, val count: Int)

data class MedicationSpan(val name: String, val start: LocalDate?, val end: LocalDate?, val active: Boolean)

/**
 * Deterministic analytics. Every number is computed by this code from stored records; nothing is estimated,
 * interpolated or generated. Empty input gives empty output, never a placeholder value.
 */
object Analytics {
    fun bucketStart(date: LocalDate, g: Granularity): LocalDate = when (g) {
        Granularity.RAW, Granularity.DAY -> date
        Granularity.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Granularity.MONTH -> date.withDayOfMonth(1)
    }

    private fun next(d: LocalDate, g: Granularity): LocalDate = when (g) {
        Granularity.RAW, Granularity.DAY -> d.plusDays(1)
        Granularity.WEEK -> d.plusWeeks(1)
        Granularity.MONTH -> d.plusMonths(1)
    }

    /** Mean value per bucket (RAW returns points unchanged, sorted). Buckets are labelled by their start, at local noon. */
    fun aggregate(points: List<DataPoint>, g: Granularity, zone: ZoneId): List<DataPoint> {
        val sorted = points.sortedBy { it.at }
        if (g == Granularity.RAW) return sorted
        return sorted.groupBy { bucketStart(it.at.atZone(zone).toLocalDate(), g) }
            .map { (day, ps) -> DataPoint(day.atTime(12, 0).atZone(zone).toInstant(), round3(ps.map { it.value }.average()), "n=${ps.size}") }
            .sortedBy { it.at }
    }

    fun stats(points: List<DataPoint>): SeriesStats? {
        if (points.isEmpty()) return null
        val sorted = points.sortedBy { it.at }
        val v = sorted.map { it.value }
        return SeriesStats(v.size, v.min(), v.max(), round3(v.average()), sorted.first(), sorted.last())
    }

    /** Counts per bucket between [from] and [to] inclusive, with zero-filled empty buckets. */
    fun countBuckets(times: List<Instant>, g: Granularity, zone: ZoneId, from: LocalDate, to: LocalDate): List<CountBucket> {
        val counts = times.groupingBy { bucketStart(it.atZone(zone).toLocalDate(), g) }.eachCount()
        val out = mutableListOf<CountBucket>()
        var d = bucketStart(from, g)
        val end = bucketStart(to, g)
        while (!d.isAfter(end)) {
            out += CountBucket(d, counts[d] ?: 0)
            d = next(d, g)
        }
        return out
    }

    /** Minutes asleep per local calendar day; sessions crossing midnight are split across days. */
    fun sleepMinutesPerDay(sessions: List<Pair<Instant, Instant>>, zone: ZoneId): Map<LocalDate, Long> {
        val out = sortedMapOf<LocalDate, Long>()
        sessions.forEach { (start, end) ->
            var cursor = start
            while (cursor.isBefore(end)) {
                val day = cursor.atZone(zone).toLocalDate()
                val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
                val segEnd = if (end.isBefore(dayEnd)) end else dayEnd
                out[day] = (out[day] ?: 0L) + java.time.Duration.between(cursor, segEnd).toMinutes()
                cursor = segEnd
            }
        }
        return out
    }

    fun inRange(points: List<DataPoint>, from: Instant?, to: Instant?) =
        points.filter { (from == null || !it.at.isBefore(from)) && (to == null || it.at.isBefore(to)) }

    fun topCounts(values: List<String>, n: Int): List<Pair<String, Int>> =
        values.groupingBy { NameMatching.normalize(it) }.eachCount().entries
            .map { (k, c) -> (values.first { v -> NameMatching.normalize(v) == k }) to c }
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
            .take(n)

    private fun round3(v: Double) = Math.round(v * 1000) / 1000.0
}
