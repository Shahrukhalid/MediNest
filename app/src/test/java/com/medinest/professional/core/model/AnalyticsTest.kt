package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AnalyticsTest {
    private val z = ZoneId.of("Asia/Karachi")
    private fun at(s: String) = Instant.parse(s)

    @Test fun aggregationUsesMeanPerBucketAndNeverInvents() {
        val pts = listOf(
            DataPoint(at("2026-12-01T05:00:00Z"), 70.0), DataPoint(at("2026-12-01T10:00:00Z"), 72.0),
            DataPoint(at("2026-12-03T05:00:00Z"), 71.0), DataPoint(at("2026-12-15T05:00:00Z"), 69.0),
        )
        val daily = Analytics.aggregate(pts, Granularity.DAY, z)
        assertEquals(listOf(71.0, 71.0, 69.0), daily.map { it.value })
        assertEquals("n=2", daily.first().label)
        val weekly = Analytics.aggregate(pts, Granularity.WEEK, z)
        assertEquals(2, weekly.size) // Dec 1–3 share the week of Mon 30 Nov; Dec 15 is a new week. Empty weeks are not filled.
        assertEquals(71.0, weekly.first().value, 1e-9)
        assertEquals(pts.size, Analytics.aggregate(pts.reversed(), Granularity.RAW, z).size)
        assertTrue(Analytics.aggregate(emptyList(), Granularity.MONTH, z).isEmpty())
    }

    @Test fun statsAreExact() {
        val s = Analytics.stats(listOf(DataPoint(at("2026-01-01T00:00:00Z"), 10.0), DataPoint(at("2026-03-01T00:00:00Z"), 13.0), DataPoint(at("2026-02-01T00:00:00Z"), 7.0)))!!
        assertEquals(3, s.count); assertEquals(7.0, s.min, 0.0); assertEquals(13.0, s.max, 0.0); assertEquals(10.0, s.mean, 0.0)
        assertEquals(3.0, s.change, 0.0)
        assertNull(Analytics.stats(emptyList()))
    }

    @Test fun countBucketsAreZeroFilled() {
        val times = listOf(at("2026-10-05T10:00:00Z"), at("2026-10-20T10:00:00Z"), at("2026-12-01T10:00:00Z"))
        val b = Analytics.countBuckets(times, Granularity.MONTH, z, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 5))
        assertEquals(listOf(2, 0, 1), b.map { it.count })
        assertEquals(LocalDate.of(2026, 11, 1), b[1].start)
    }

    @Test fun sleepIsSplitAtLocalMidnight() {
        // 22:00–06:00 Karachi time (UTC+5) = 17:00Z–01:00Z
        val m = Analytics.sleepMinutesPerDay(listOf(at("2026-12-01T17:00:00Z") to at("2026-12-02T01:00:00Z")), z)
        assertEquals(120L, m[LocalDate.of(2026, 12, 1)])
        assertEquals(360L, m[LocalDate.of(2026, 12, 2)])
    }

    @Test fun topCountsGroupByNormalizedName() {
        val top = Analytics.topCounts(listOf("Hypertension", "hypertension ", "Asthma", "HYPERTENSION", "Asthma", "Otitis media"), 2)
        assertEquals(listOf(3, 2), top.map { it.second })
        assertEquals("asthma", top[1].first.lowercase())
    }
}
