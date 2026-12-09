package com.medinest.professional.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PregnancyGuideTest {
    @Test fun dueDateWeekAndNextContact() {
        val lmp = LocalDate.of(2026, 6, 1)
        val s = PregnancyGuide.status(lmp, lmp.plusDays(150))!!
        assertEquals(lmp.plusDays(280), s.dueDate)
        assertEquals(21, s.weeks); assertEquals(3, s.days); assertEquals(2, s.trimester)
        assertEquals(26, s.nextContactWeek)
        assertEquals(lmp.plusWeeks(26), s.nextContactDate)
    }

    @Test fun rejectsFutureOrOldDates() {
        val today = LocalDate.of(2026, 12, 9)
        assertNull(PregnancyGuide.status(today.plusDays(1), today))
        assertNull(PregnancyGuide.status(today.minusWeeks(45), today))
    }
}
