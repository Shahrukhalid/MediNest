package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitPrepDocumentTest {
    @Test fun listsOutOfRangeLabsAndLeavesSpaceForQuestions() {
        val today = LocalDate.of(2026, 12, 9)
        val p = FhirExportInput(
            "p", null, "Sara Khan", LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            listOf(FhirAllergy("a", "Penicillin", "Rash", "SEVERE", Instant.EPOCH)),
            listOf(FhirCondition("c", "Asthma", "ACTIVE", Instant.EPOCH)),
            listOf(FhirVital("v", "WEIGHT", 62.0, null, Instant.parse("2026-12-01T10:00:00Z"))),
            listOf(
                FhirLab("l1", "HbA1c", "7.1", 7.1, "%", 4.0, 5.6, today.minusDays(20)),
                FhirLab("l2", "Hb", "13", 13.0, "g/dL", 12.0, 15.0, today.minusDays(20)),
                FhirLab("l3", "TSH", "9", 9.0, "mIU/L", 0.4, 4.0, today.minusYears(2)),
            ),
            listOf(FhirMedication("m", "Salbutamol", "salbutamol", "2 puffs as needed", true, null)),
        )
        val text = VisitPrepDocument.lines(p, 92.4, today).joinToString("\n") { it.first }
        listOf("Penicillin", "Asthma", "Salbutamol", "92%", "HbA1c", "Questions for the doctor").forEach { assertTrue(it, text.contains(it)) }
        assertFalse(text.contains("Hb: 13"))
        assertFalse(text.contains("TSH"))
    }
}
