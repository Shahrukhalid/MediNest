package com.medinest.professional.core.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpiScheduleTest {
    @Test fun skipsRecordedDosesAndDatesTheRestFromBirth() {
        val dob = LocalDate.of(2026, 1, 1)
        val missing = EpiSchedulePakistan.missing(dob, listOf("BCG" to "Birth", "opv" to "0"))
        assertEquals(EpiSchedulePakistan.doses.size - 2, missing.size)
        assertTrue(missing.none { it.first.vaccine == "BCG" })
        assertEquals(dob.plusWeeks(6), missing.first { it.first.vaccine == "Pentavalent" && it.first.dose == "1" }.second)
        assertEquals(dob.plusDays(456), missing.first { it.first.dose == "2" && it.first.vaccine.startsWith("Measles") }.second)
    }
}
