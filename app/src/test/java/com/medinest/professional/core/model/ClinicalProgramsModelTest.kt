package com.medinest.professional.core.model

import com.medinest.professional.core.ai.offline.RecordText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ClinicalProgramsModelTest {

    @Test
    fun chronicEvaluatorRequiresApprovedTargetForCue() {
        val draft = ChronicCareTarget(
            id = "t1", patientId = "p1", conditionType = ChronicConditionType.DIABETES,
            targetLabel = "Fasting glucose", targetMin = 80.0, targetMax = 130.0, unit = "mg/dL",
            notes = null, approvedByDoctorId = null, approvedAt = null, active = true, createdAt = Instant.now(),
        )
        assertNull(ChronicEvaluator.targetCue(150.0, draft))

        val approved = draft.copy(approvedByDoctorId = "doc1", approvedAt = Instant.now())
        assertTrue(ChronicEvaluator.targetCue(150.0, approved)!!.contains("Above approved target"))
        assertEquals("Within approved target", ChronicEvaluator.targetCue(105.0, approved))
        assertTrue(ChronicEvaluator.targetCue(65.0, approved)!!.contains("Below approved target"))
    }

    @Test
    fun prescriptionOcrParserExtractsDraftCandidatesWithProvenance() {
        val raw = """
            Dr. Clinic
            1. Metformin 500 mg twice daily after meals
            2) Amlodipine 5mg OD
            Follow up in 2 weeks
        """.trimIndent()
        val parsed = PrescriptionOcrParser.parse(raw)
        assertEquals(2, parsed.size)
        assertEquals("Metformin", parsed[0].medicineName)
        assertEquals("500 mg", parsed[0].strength)
        assertTrue(parsed[0].frequencyCue!!.contains("twice daily", ignoreCase = true))
        assertTrue(parsed[0].provenance.contains("OCR-extracted draft"))
        assertEquals("Amlodipine", parsed[1].medicineName)
        assertEquals("OD", parsed[1].frequencyCue)
    }

    @Test
    fun recordTextChunksScoresAndRoundTripsVectors() {
        val passages = listOf(
            "Patient presented with acute wheezing and peak expiratory flow drop to 280 L/min.",
            "Routine blood pressure measurement 118/76 mmHg during wellness check.",
        )
        val scores = RecordText.keywordScores("asthma wheezing peak flow", passages)
        assertTrue(scores[0] > scores[1])
        assertTrue(scores[0] > 0.0)

        val vec = floatArrayOf(0.5f, -0.25f, 1.0f)
        val decoded = RecordText.decode(RecordText.encode(vec))
        assertEquals(1.0, RecordText.cosine(vec, decoded), 1e-6)
        assertNotNull(RecordText.hash("sample record text"))
    }
}
