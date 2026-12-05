package com.medinest.professional.core.model

import com.medinest.professional.core.data.PrescriptionPrintData
import com.medinest.professional.core.data.WarningCodec
import com.medinest.professional.feature.prescription.PrescriptionPrinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class MedicationSafetyTest {
    private fun item(name: String, ingredient: String) = PrescriptionItemInput(medicineName = name, activeIngredient = ingredient)
    private fun kinds(name: String, ingredient: String, allergies: List<String>, active: List<String> = emptyList()) =
        MedicationSafety.check(item(name, ingredient), allergies, active).map { it.kind }

    @Test fun directAllergyMatch() = assertEquals(listOf(WarningKind.ALLERGY_DIRECT), kinds("Brufen", "Ibuprofen", listOf("ibuprofen")))

    @Test fun drugClassMatch() {
        assertEquals(listOf(WarningKind.ALLERGY_CLASS), kinds("Amoxil", "Amoxicillin", listOf("Penicillin")))
        assertEquals(listOf(WarningKind.ALLERGY_CLASS), kinds("Naprosyn", "Naproxen", listOf("NSAIDs")))
        assertEquals(listOf(WarningKind.ALLERGY_CLASS), kinds("Septran", "Sulfamethoxazole + Trimethoprim", listOf("Sulfa drugs")))
    }

    @Test fun penicillinCephalosporinIsOnlyPossibleCrossReactivity() =
        assertEquals(listOf(WarningKind.ALLERGY_CROSS_REACTIVITY), kinds("Keflex", "Cefalexin", listOf("penicillin")))

    @Test fun noFalsePositivesForUnrelatedDrugs() {
        assertTrue(kinds("Panadol", "Paracetamol", listOf("Penicillin", "Latex")).isEmpty())
        assertTrue(kinds("Augmentin", "Amoxicillin", listOf("egg")).isEmpty())
    }

    @Test fun duplicateTherapy() =
        assertEquals(listOf(WarningKind.DUPLICATE_THERAPY), kinds("Glucophage", "Metformin", emptyList(), listOf("metformin")))

    @Test fun warningsSurviveStorage() {
        val w = listOf(SafetyWarning(WarningKind.ALLERGY_CLASS, "pen\tcillin", "line\nbreak"))
        assertEquals(listOf(SafetyWarning(WarningKind.ALLERGY_CLASS, "pen cillin", "line break")), WarningCodec.decode(WarningCodec.encode(w)))
        assertTrue(WarningCodec.decode(null).isEmpty())
    }

    @Test fun printedPrescriptionContainsEssentials() {
        val patient = Patient("p", 12, "Ali Raza", LocalDate.of(2022, 6, 1), Sex.MALE, null, null, null, null, null, null, Instant.EPOCH)
        val rx = Prescription("abcdef123456", "p", null, "d", "Dr Hina", PrescriptionStatus.ISSUED, Instant.EPOCH, Instant.EPOCH, "Dispense syrup", null, 1)
        val item = PrescriptionItem("i", PrescriptionItemInput(null, "Calpol", "Paracetamol", "120 mg/5 ml", "5 ml", "Oral", "Every 8 hours", "3 days", "1 bottle", "After food"), emptyList(), null)
        val clinic = Clinic("c", "Sunrise Clinic", "Main Rd", "0300", null, null, "UTC", "MBBS, FCPS")
        val text = PrescriptionPrinter.buildLines(PrescriptionPrintData(clinic, patient, rx, listOf(item), 12.4), LocalDate.of(2026, 12, 5))
            .joinToString("\n") { it.first }
        listOf("Sunrise Clinic", "MN-000012", "4 y 6 m", "Weight: 12.4 kg", "1. Calpol 120 mg/5 ml (Paracetamol)", "5 ml · Oral · Every 8 hours · for 3 days · Qty: 1 bottle",
            "Dispense syrup", "Prescriber: Dr Hina", "Rx no.: ABCDEF12").forEach { assertTrue("missing: $it", text.contains(it)) }
    }
}
