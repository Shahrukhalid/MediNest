package com.medinest.professional.feature.consultation

import com.medinest.professional.core.model.Diagnosis
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.Encounter
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.Sex
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class VisitSummaryPrinterTest {
    private val patient = Patient("p", 7, "Ayesha Khan", LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null, null, null, null, null, Instant.EPOCH)
    private val encounter = Encounter(
        "e", "p", "d", "Dr Ali", Instant.parse("2026-12-01T10:00:00Z"), EncounterStatus.FINALIZED,
        EncounterContent(
            chiefComplaint = "Cough for a week", examinationFindings = "Crackles left base", assessment = "Likely CAP",
            treatmentPlan = "Rest and fluids", followUpInstructions = "Return if fever persists", followUpDate = LocalDate.of(2026, 12, 8),
            notes = "INTERNAL: consider CXR",
        ),
        1, Instant.parse("2026-12-01T10:30:00Z"),
    )
    private val dx = listOf(
        Diagnosis("1", "Community-acquired pneumonia", "J18.9", DiagnosisCertainty.CONFIRMED, true, false),
        Diagnosis("2", "Pulmonary embolism", null, DiagnosisCertainty.DIFFERENTIAL, false, false),
        Diagnosis("3", "Asthma", null, DiagnosisCertainty.CONFIRMED, false, true),
    )

    private fun text(lang: SummaryLanguage) = VisitSummaryPrinter.buildLines(patient, encounter, dx, lang).joinToString("\n") { it.first }

    @Test
    fun includesPatientFacingContent() {
        val t = text(SummaryLanguage.ENGLISH)
        assertTrue(t.contains("Cough for a week"))
        assertTrue(t.contains("Community-acquired pneumonia"))
        assertTrue(t.contains("Rest and fluids"))
        assertTrue(t.contains("2026-12-08"))
    }

    @Test
    fun leavesOutClinicianOnlyContent() {
        val t = text(SummaryLanguage.ENGLISH)
        assertFalse(t.contains("Crackles"))
        assertFalse(t.contains("Likely CAP"))
        assertFalse(t.contains("INTERNAL"))
        assertFalse(t.contains("J18.9"))
        assertFalse(t.contains("Pulmonary embolism")) // differential
        assertFalse(t.contains("Asthma")) // entered in error
    }

    @Test
    fun urduUsesUrduHeadings() {
        val t = text(SummaryLanguage.URDU)
        assertTrue(t.contains("آپ کے معائنے کا خلاصہ"))
        assertTrue(t.contains("Cough for a week"))
    }
}
