package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class DailyReportsTest {
    private val t0 = Instant.parse("2026-12-07T08:00:00Z")
    private fun item(k: ActivityKind, title: String, detail: String? = null, patient: String = "p1", name: String? = "Sara") =
        ActivityItem(k, title, patient, name, title, detail, t0)

    @Test fun doseSummaryCountsGivenSkippedMissedAndPending() {
        val slots = listOf(
            DoseSlot("r", "m", "", t0, "GIVEN"),
            DoseSlot("r", "m", "", t0.plusSeconds(3600), "SKIPPED"),
            DoseSlot("r", "m", "", t0.plusSeconds(7200), null),
            DoseSlot("r", "m", "", t0.plusSeconds(36000), null),
        )
        assertEquals(DoseSummary(1, 1, 1, 1), DailyReports.doses(slots, t0.plusSeconds(10000)))
    }

    @Test fun patientReportUsesRecordedValuesOnly() {
        val items = listOf(item(ActivityKind.FEED, "BOTTLE", "120.0"), item(ActivityKind.FEED, "BREAST", null), item(ActivityKind.SLEEP, "NAP", "95"),
            item(ActivityKind.DIGESTION, "WET"), item(ActivityKind.LAB, "CBC", "VERIFIED"), item(ActivityKind.CONSULT, "Cough", "FINALIZED"))
        val r = DailyReports.patient("Sara", LocalDate.of(2026, 12, 7), items, listOf(DayVital("BLOOD_PRESSURE", 120.0, 80.0, "mmHg", t0)), DoseSummary(0, 0, 0, 0))
        assertEquals(2, r.feeds); assertEquals(120.0, r.feedMl, 0.0); assertEquals(95L, r.sleepMinutes); assertEquals(1, r.nappies)
        assertEquals(1, r.reports.size); assertEquals(1, r.visits.size)
        assertEquals(3, r.counts[ActivityGroup.CARE].let { (it ?: 0) - 1 })   // feeds + sleep + digestion = 4 care items
        val lines = DailyReports.lines(r, "Dr Khan")
        val text = lines.joinToString("\n") { it.first }
        assertTrue(lines.all { it.second in 0..3 })
        assertTrue(text.contains("120/80 mmHg")); assertTrue(text.contains("needs clinical review")); assertTrue(!text.contains("Nothing was recorded"))
    }

    @Test fun solidFoodNamedNumbersDoNotInflateLiquidMl() {
        val items = listOf(
            item(ActivityKind.FEED, "SOLIDS", "120"),
            item(ActivityKind.FEED, "FORMULA", "90.0"),
        )
        val r = DailyReports.patient("Sara", LocalDate.of(2026, 12, 7), items, emptyList(), DoseSummary(0, 0, 0, 0))
        assertEquals(2, r.feeds)
        assertEquals(90.0, r.feedMl, 0.0)
    }

    @Test fun emptyDaySaysSo() {
        val r = DailyReports.patient("Sara", LocalDate.of(2026, 12, 7), emptyList(), emptyList(), DoseSummary(0, 0, 0, 0))
        assertTrue(r.isEmpty)
        assertTrue(DailyReports.lines(r, "x").any { it.first.startsWith("Nothing was recorded") })
    }

    @Test fun clinicReportCountsAndRanksBusiestPatients() {
        val items = listOf(item(ActivityKind.CONSULT, "a"), item(ActivityKind.LAB, "b"), item(ActivityKind.LAB, "c", patient = "p2", name = "Bilal"),
            item(ActivityKind.AI, "d"), item(ActivityKind.DOCUMENT, "e"))
        val r = DailyReports.clinic(LocalDate.of(2026, 12, 7), items, mapOf("SCHEDULED" to 3, "COMPLETED" to 2), 1, DoseSummary(2, 0, 1, 0))
        assertEquals(5, r.appointmentTotal); assertEquals(1, r.consultations); assertEquals(2, r.labReports); assertEquals(1, r.aiDrafts)
        assertEquals("Sara" to 4, r.busiest.first())
        assertTrue(DailyReports.lines(r, "x").any { it.first.contains("completed 2") })
    }
}
