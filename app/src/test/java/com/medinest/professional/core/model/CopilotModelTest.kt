package com.medinest.professional.core.model

import com.medinest.professional.core.data.DailyDigest
import com.medinest.professional.core.data.DailyDigestText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CopilotModelTest {
    private val id = Redactor.Identifiers("Ayaan Khan", "MN-000042", "0300-1234567", "mother@example.com", "House 12, Street 4, Lahore", LocalDate.of(2021, 3, 5))

    @Test fun redactsKnownIdentifiersButKeepsClinicalValues() {
        val text = """
            Name: AYAAN KHAN   MRN: MN-000042   DOB: 05/03/2021
            Address: House 12, Street 4, Lahore  Phone: 0300-1234567  email mother@example.com
            CNIC 35202-1234567-1
            Hb 11.2 g/dL (11.5 - 13.5)   PLT 250 150 - 450   WBC 7.5
            Mild hepatomegaly, 2021 follow up. Dr Khan reviewed.
        """.trimIndent()
        val r = Redactor.redact(text, id)
        listOf("AYAAN", "KHAN", "Khan", "MN-000042", "05/03/2021", "House 12", "1234567", "mother@example.com").forEach { assertFalse("leaked $it in $r", r.contains(it)) }
        assertTrue(r.contains("Hb 11.2 g/dL (11.5 - 13.5)"))
        assertTrue(r.contains("PLT 250 150 - 450"))
        assertTrue(r.contains("Mild hepatomegaly"))
    }

    @Test fun digestUsesCountsOnly() {
        val d = DailyDigest(appointmentsToday = 1, analyzed24h = 3, draftsPending = 4, activePatients = 2, patientReports = 2)
        assertEquals("1 appointment today · 3 reports analyzed · 4 AI drafts to review", DailyDigestText.summary(d))
        assertTrue(DailyDigestText.details(d).contains("2 patients had new results or visits yesterday; 2 daily reports were drafted for review."))
        assertTrue(DailyDigestText.details(d.copy(activePatients = 0)).contains("No new results"))
    }
}
