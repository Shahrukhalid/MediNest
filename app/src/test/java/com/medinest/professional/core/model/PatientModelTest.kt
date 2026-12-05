package com.medinest.professional.core.model

import com.medinest.professional.core.database.dao.PatientQueries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PatientModelTest {
    private val today = LocalDate.of(2026, 12, 5)

    @Test fun pediatricAgesAreNeverRoundedToZeroYears() {
        assertEquals("10 days", PatientAge.describe(today.minusDays(10), today))
        assertEquals("1 day", PatientAge.describe(today.minusDays(1), today))
        assertEquals("7 months", PatientAge.describe(today.minusMonths(7), today))
        assertEquals("2 y 6 m", PatientAge.describe(today.minusYears(2).minusMonths(6), today))
        assertEquals("34 years", PatientAge.describe(today.minusYears(34), today))
        assertEquals("—", PatientAge.describe(today.plusDays(1), today))
    }

    @Test fun childBoundaryIs18() {
        assertTrue(PatientAge.isChild(today.minusYears(18).plusDays(1), today))
        assertFalse(PatientAge.isChild(today.minusYears(18), today))
    }

    @Test fun nameNormalizationAndSimilarity() {
        assertEquals("ayesha khan", NameMatching.normalize("  Áyesha   KHAN. "))
        assertTrue(NameMatching.similar("ayesha khan", "aysha khan"))
        assertTrue(NameMatching.similar("ayesha khan", "khan ayesha"))
        assertFalse(NameMatching.similar("ayesha khan", "omar farooq"))
    }

    @Test fun phoneDigitsUseLastTen() {
        assertEquals("3001234567", NameMatching.phoneDigits("+92 300 123-4567"))
        assertNull(NameMatching.phoneDigits("123"))
    }

    @Test fun patientNumbersRoundTrip() {
        assertEquals("MN-000123", formatPatientNumber(123))
        assertEquals(123L, parsePatientNumber("MN-000123"))
        assertEquals(123L, parsePatientNumber("mn123"))
        assertEquals(42L, parsePatientNumber("42"))
        assertNull(parsePatientNumber("ayesha"))
    }

    @Test fun directoryQueryBindsUserInputInsteadOfConcatenating() {
        val q = PatientQueries.list("c1", "doc1", "%x\\%%", null, null, "FEMALE", 100, null, null, "NEWEST")
        assertFalse(q.sql.contains("FEMALE"))
        assertTrue(q.sql.contains("staff_patient_access"))
        assertTrue(q.sql.endsWith("ORDER BY p.registered_at DESC"))
        assertEquals(6, q.argCount)
        assertEquals("100\\%\\_a", PatientQueries.escapeLike("100%_a"))
    }
}
