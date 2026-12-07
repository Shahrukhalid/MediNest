package com.medinest.professional.core.model

import com.medinest.professional.feature.consultation.ConsultationPrinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ClinicalModelTest {
    private fun rejects(input: VitalInput) = try { VitalValidation.parse(input); false } catch (e: ValidationException) { true }

    @Test fun plausibilityChecksCatchTypos() {
        assertTrue(rejects(VitalInput(VitalType.HEART_RATE, "1200")))
        assertTrue(rejects(VitalInput(VitalType.TEMPERATURE, "98.6")))  // Fahrenheit typed into °C
        assertTrue(rejects(VitalInput(VitalType.HEART_RATE, "abc")))
        assertTrue(rejects(VitalInput(VitalType.BLOOD_PRESSURE, "120", "130")))  // diastolic >= systolic
        assertTrue(rejects(VitalInput(VitalType.BLOOD_PRESSURE, "120", "")))
        assertEquals(120.0 to 80.0, VitalValidation.parse(VitalInput(VitalType.BLOOD_PRESSURE, "120", "80")))
        assertEquals(37.5 to null, VitalValidation.parse(VitalInput(VitalType.TEMPERATURE, "37,5")))
    }

    @Test fun adultRangesAreNeverAppliedToChildren() {
        VitalType.entries.forEach { t ->
            assertEquals(RangeStatus.NOT_ASSESSED, VitalReference.assess(t, 180.0, 120.0, ageYears = 4))
        }
        assertEquals(RangeStatus.ABOVE, VitalReference.assess(VitalType.HEART_RATE, 130.0, null, 40))
        assertEquals(RangeStatus.WITHIN, VitalReference.assess(VitalType.BLOOD_PRESSURE, 118.0, 76.0, 40))
        assertEquals(RangeStatus.ABOVE, VitalReference.assess(VitalType.BLOOD_PRESSURE, 132.0, 92.0, 40))
        assertEquals(RangeStatus.BELOW, VitalReference.assess(VitalType.OXYGEN_SATURATION, 91.0, null, 40))
    }

    @Test fun pediatricVitalAgeBandsUsePediatricReferencesAndNeverAdultBp() {
        assertEquals(RangeStatus.WITHIN, PediatricVitalReference.assess(VitalType.HEART_RATE, 140.0, ageMonths = 0).status)
        assertEquals(RangeStatus.ABOVE, PediatricVitalReference.assess(VitalType.HEART_RATE, 150.0, ageMonths = 120).status)
        assertEquals(RangeStatus.WITHIN, PediatricVitalReference.assess(VitalType.RESPIRATORY_RATE, 35.0, ageMonths = 6).status)
        assertEquals(RangeStatus.BELOW, PediatricVitalReference.assess(VitalType.OXYGEN_SATURATION, 92.0, ageMonths = 48).status)
        assertEquals(RangeStatus.NOT_ASSESSED, PediatricVitalReference.assess(VitalType.BLOOD_PRESSURE, 100.0, ageMonths = 48).status)
        assertTrue(PediatricVitalReference.SOURCE.contains("PALS"))
    }

    @Test fun bmiIsCalculatedAndOnlyCategorisedForAdults() {
        val bmi = Bmi.compute(70.0, 175.0)
        assertEquals(22.9, bmi, 0.001)
        assertEquals("Normal range", Bmi.adultCategory(bmi, 30))
        assertNull(Bmi.adultCategory(bmi, 12))
    }

    @Test fun diffListsOnlyChangedFields() {
        val a = EncounterContent(chiefComplaint = "Cough", assessment = "Viral URTI")
        val b = a.copy(assessment = "Acute bronchitis", followUpDate = LocalDate.of(2026, 12, 12))
        assertEquals(
            listOf(Triple("assessment", "Viral URTI", "Acute bronchitis"), Triple("followUpDate", "", "2026-12-12")),
            a.diff(b),
        )
        assertTrue(a.diff(a).isEmpty())
    }

    @Test fun printedSummaryExcludesErroneousDiagnosesAndShowsAmendments() {
        val p = Patient("p", 7, "Sara Ali", LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null, null, null, null, null, Instant.EPOCH)
        val e = Encounter("e", "p", "d", "Dr X", Instant.EPOCH, EncounterStatus.FINALIZED, EncounterContent(chiefComplaint = "Fever"), 2, Instant.EPOCH)
        val dx = listOf(
            Diagnosis("1", "Influenza", "J11", DiagnosisCertainty.PROVISIONAL, true, false),
            Diagnosis("2", "Wrong one", null, DiagnosisCertainty.CONFIRMED, false, true),
        )
        val am = listOf(Amendment("assessment", "a", "b", "typo", Instant.EPOCH, "Dr X"))
        val text = ConsultationPrinter.buildLines(p, e, dx, am).joinToString("\n") { it.first }
        assertTrue(text.contains("MN-000007"))
        assertTrue(text.contains("Influenza [J11]"))
        assertTrue(!text.contains("Wrong one"))
        assertTrue(text.contains("reason: typo"))
        assertTrue(text.contains("amended 1×"))
    }
}
