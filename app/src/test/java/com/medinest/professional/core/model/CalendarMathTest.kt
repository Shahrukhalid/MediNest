package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CalendarMathTest {
    private val karachi = ZoneId.of("Asia/Karachi")

    @Test fun clinicLocalTimeBecomesAnAbsoluteInstant() {
        assertEquals(Instant.parse("2026-12-07T04:30:00Z"), CalendarMath.toInstant(LocalDate.of(2026, 12, 7), "09:30", karachi))
        // The stored instant does not depend on the device timezone, so changing the device zone cannot move it.
        val ny = ZoneId.of("America/New_York")
        assertEquals(Instant.parse("2026-12-07T14:30:00Z"), CalendarMath.toInstant(LocalDate.of(2026, 12, 7), "09:30", ny))
    }

    @Test fun daylightSavingGapIsResolvedForward() {
        // 02:30 does not exist on 8 March 2026 in New York; java.time moves it forward by the gap length.
        val i = CalendarMath.toInstant(LocalDate.of(2026, 3, 8), "02:30", ZoneId.of("America/New_York"))
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), i)
    }

    @Test fun rejectsMalformedTimes() {
        listOf("9", "24:00", "09:60", "ab:cd", "9:30:00").forEach { t ->
            assertTrue(t, runCatching { CalendarMath.toInstant(LocalDate.of(2026, 1, 1), t, karachi) }.exceptionOrNull() is ValidationException)
        }
    }

    @Test fun rangesAndNavigation() {
        val wed = LocalDate.of(2026, 12, 9)
        val (from, to) = CalendarMath.range(CalendarView.WEEK, wed, karachi)
        assertEquals(LocalDate.of(2026, 12, 7), from.atZone(karachi).toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 14), to.atZone(karachi).toLocalDate())
        val (mf, mt) = CalendarMath.range(CalendarView.MONTH, wed, karachi)
        assertEquals(LocalDate.of(2026, 12, 1), mf.atZone(karachi).toLocalDate())
        assertEquals(LocalDate.of(2027, 1, 1), mt.atZone(karachi).toLocalDate())
        assertEquals(LocalDate.of(2027, 1, 9), CalendarMath.shift(CalendarView.MONTH, wed, true))
        assertEquals(LocalDate.of(2026, 12, 2), CalendarMath.shift(CalendarView.WEEK, wed, false))
    }

    @Test fun overlapIsHalfOpen() {
        val a = Instant.parse("2026-12-07T09:00:00Z"); val b = Instant.parse("2026-12-07T09:20:00Z")
        assertFalse(CalendarMath.overlaps(a, b, b, b.plusSeconds(600)))
        assertTrue(CalendarMath.overlaps(a, b, a.plusSeconds(600), b.plusSeconds(600)))
    }
}
