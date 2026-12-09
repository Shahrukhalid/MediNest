package com.medinest.professional.feature.patients

import com.medinest.professional.core.model.AdvanceDirective
import com.medinest.professional.core.model.Allergy
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.BloodGroup
import com.medinest.professional.core.model.EmergencyContact
import com.medinest.professional.core.model.EmergencyInfo
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientTag
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.TagColor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class EmergencyCardTextTest {
    private val patient = Patient("p1", 7, "Zainab Malik", LocalDate.of(1990, 3, 4), Sex.FEMALE, "0300", null, null, BloodGroup.O_NEG, null, null, Instant.EPOCH)
    private val info = EmergencyInfo("35202-1234567-8", "AB1234567", "Urdu", true, AdvanceDirective.DNR, null, "Type 1 diabetes, insulin", Instant.EPOCH)

    @Test fun summaryHasWhatRespondersNeedAndNoIdentityDocuments() {
        val text = EmergencyCardText.render(
            EmergencyCardData(
                patient, info,
                listOf(Allergy("a", "Penicillin", "Anaphylaxis", AllergySeverity.SEVERE, Instant.EPOCH)),
                emptyList(), listOf("Insulin glargine 20 units nightly"),
                listOf(PatientTag("t", "Epilepsy", TagColor.RED, true)),
                EmergencyContact(null, "Ali Malik", "Husband", "0300 1234567"),
            ),
            today = LocalDate.of(2026, 12, 8),
        )
        listOf(
            "Zainab Malik", "Blood group: O−", "ALERT: Type 1 diabetes, insulin", "ALERT: Epilepsy", "Penicillin (Anaphylaxis) SEVERE",
            "Insulin glargine", "Do not resuscitate", "Organ donor: yes", "Language: Urdu", "Ali Malik (Husband), 0300 1234567",
        ).forEach { assertTrue("missing: $it\n$text", text.contains(it)) }
        assertFalse(text.contains("35202"))
        assertFalse(text.contains("AB1234567"))
    }

    @Test fun emptyRecordSaysNoAllergiesRecorded() {
        val text = EmergencyCardText.render(
            EmergencyCardData(patient.copy(bloodGroup = null), null, emptyList(), emptyList(), emptyList(), emptyList(), null),
            LocalDate.of(2026, 12, 8),
        )
        assertTrue(text.contains("Allergies: none recorded"))
        assertFalse(text.contains("Blood group"))
    }

    @Test fun qrTextStaysSmallAndKeepsTheMostImportantLines() {
        val many = (1..60).map { "Medicine number $it 500 mg twice daily" }
        val d = EmergencyCardData(
            patient, info,
            listOf(Allergy("a", "Penicillin", "Anaphylaxis", AllergySeverity.SEVERE, Instant.EPOCH), Allergy("b", "Dust", null, AllergySeverity.MILD, Instant.EPOCH)),
            emptyList(), many, listOf(PatientTag("t", "Epilepsy", TagColor.RED, true)),
            EmergencyContact(null, "Ali Malik", "Husband", "0300 1234567"),
        )
        val qr = EmergencyCardText.qr(d, LocalDate.of(2026, 12, 8))
        assertTrue(qr.toByteArray(Charsets.UTF_8).size <= EmergencyCardText.QR_MAX_BYTES)
        listOf("Zainab Malik", "Blood: O−", "ALERT: Epilepsy", "SEVERE ALLERGY: Penicillin", "Contact: Ali Malik").forEach { assertTrue("missing $it", qr.contains(it)) }
        assertFalse(qr.contains("35202"))
    }

    @Test fun lockScreenQrHasNoSurnameOrBirthDate() {
        val d = EmergencyCardData(
            patient, info,
            listOf(Allergy("a", "Penicillin", "Anaphylaxis", AllergySeverity.SEVERE, Instant.EPOCH)),
            emptyList(), listOf("Metformin 500 mg"), emptyList(),
            EmergencyContact(null, "Ali Malik", "Husband", "0300 1234567"),
        )
        val qr = EmergencyCardText.lockScreenQr(d)
        assertTrue(qr.contains("EMERGENCY ID: Zainab"))
        assertTrue(qr.contains("SEVERE ALLERGY: Penicillin"))
        assertFalse(qr.contains("Zainab Malik"))
        assertFalse(qr.contains("born"))
        assertFalse(qr.contains("Metformin"))
    }
}
