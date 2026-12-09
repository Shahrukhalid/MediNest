package com.medinest.professional.core.model

import org.junit.Assert.assertTrue
import org.junit.Test

class CanITakeTest {
    @Test fun flagsAllergyDuplicateAndSameType() {
        val current = listOf(CanITake.Current("Brufen 400", "ibuprofen"))
        val allergy = CanITake.check("Amoxil", "amoxicillin", listOf("Penicillin"), current, pregnant = false)
        assertTrue(allergy.warnings.any { it.contains("same type", ignoreCase = true) || it.contains("Allergy", ignoreCase = true) })
        val dup = CanITake.check("Advil", "ibuprofen", emptyList(), current, pregnant = false)
        assertTrue(dup.warnings.any { it.contains("double dose") })
        val sameType = CanITake.check("Voltaren", "diclofenac", emptyList(), current, pregnant = true)
        assertTrue(sameType.warnings.any { it.contains("Brufen 400") })
        assertTrue(sameType.pregnant)
    }

    @Test fun noRecordsMeansNoWarnings() {
        assertTrue(CanITake.check("Panadol", "paracetamol", emptyList(), emptyList(), pregnant = false).warnings.isEmpty())
    }
}
