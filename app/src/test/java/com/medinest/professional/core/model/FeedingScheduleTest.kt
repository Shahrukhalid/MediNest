package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Scheduled feeding reminders: due once per slot, including slots just before midnight. */
class FeedingScheduleTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(d: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone)
    private val times = listOf(LocalTime.of(8, 0), LocalTime.of(23, 55))

    @Test fun slotJustBeforeMidnightIsDueAfterMidnight() {
        assertEquals("2026-12-08T23:55", ReminderSchedule.dueOccurrence(times, at(9, 0, 2)))
    }

    @Test fun eachCheckInsideTheWindowNamesTheSameOccurrence() {
        // The background check runs every 15 minutes; both runs see the same key, so the caller alerts once.
        assertEquals("2026-12-09T08:00", ReminderSchedule.dueOccurrence(times, at(9, 8, 2)))
        assertEquals("2026-12-09T08:00", ReminderSchedule.dueOccurrence(times, at(9, 8, 17)))
    }

    @Test fun nothingDueBeforeTheTimeOrLongAfterIt() {
        assertNull(ReminderSchedule.dueOccurrence(times, at(9, 7, 55)))
        assertNull(ReminderSchedule.dueOccurrence(times, at(9, 8, 25)))
    }
}
