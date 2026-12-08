package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PatientIdentifiersTest {
    @Test fun blankIsNull() = assertNull(PatientIdentifiers.nationalId("   "))
    @Test fun cnicWithDashesIsAccepted() = assertEquals("35202-1234567-1", PatientIdentifiers.nationalId(" 35202-1234567-1 "))
    @Test(expected = ValidationException::class) fun tooShortIsRejected() { PatientIdentifiers.nationalId("12") }
    @Test(expected = ValidationException::class) fun passportWithSymbolsIsRejected() { PatientIdentifiers.passport("AB-123!") }
    @Test fun passportIsUppercased() = assertEquals("AB12345", PatientIdentifiers.passport("ab12345"))
    @Test fun maskShowsLastFour() = assertEquals("•••• 67-1", PatientIdentifiers.mask("35202-1234567-1"))
    @Test fun shortValueIsFullyMasked() = assertEquals("••••", PatientIdentifiers.mask("1234"))
    @Test fun nullMaskIsNull() = assertNull(PatientIdentifiers.mask(null))
}
