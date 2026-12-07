package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderScheduleTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(h: Int, m: Int = 0, day: Int = 7) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant()

    @Test fun parsesAndFormatsSortedUniqueTimes() {
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)), ReminderSchedule.parse("20:00, 08:00,bad,08:00"))
        assertEquals("08:00,20:00", ReminderSchedule.format(listOf(LocalTime.of(20, 0), LocalTime.of(8, 0))))
    }

    @Test fun nextIsLaterTodayOrTomorrow() {
        val times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        assertEquals(at(20), ReminderSchedule.next(times, at(9), zone))
        assertEquals(at(8, day = 8), ReminderSchedule.next(times, at(21), zone))
        assertEquals("exactly at a slot means the next one", at(20), ReminderSchedule.next(times, at(8), zone))
        assertNull(ReminderSchedule.next(emptyList(), at(9), zone))
    }

    @Test fun slotsAndDueState() {
        val slots = ReminderSchedule.slots(listOf(LocalTime.of(14, 0), LocalTime.of(8, 0)), LocalDate.of(2026, 12, 7), zone)
        assertEquals(listOf(at(8), at(14)), slots)
        val due = DoseSlot("r", "m", "Amoxicillin", at(8), null)
        assertTrue(due.isDue(at(9)))
        assertFalse(due.isDue(at(7)))
        assertFalse(due.copy(outcome = "GIVEN").isDue(at(9)))
    }

    @Test fun feedOverdueOnlyOncePerFeed() {
        val last = at(10)
        assertFalse(ReminderSchedule.feedOverdue("f1", last, 180, null, at(12, 59)))
        assertTrue(ReminderSchedule.feedOverdue("f1", last, 180, null, at(13, 1)))
        assertFalse("already alerted for this feed", ReminderSchedule.feedOverdue("f1", last, 180, "f1", at(15)))
        assertFalse("alerts off", ReminderSchedule.feedOverdue("f1", last, null, null, at(15)))
        assertFalse("no feeds yet", ReminderSchedule.feedOverdue(null, null, 180, null, Instant.EPOCH))
    }
}
