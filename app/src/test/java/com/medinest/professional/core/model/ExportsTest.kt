package com.medinest.professional.core.model

import com.medinest.professional.core.data.BackupManifest
import com.medinest.professional.core.security.BackupCorruptedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ExportsTest {
    @Test fun csvEscapesAndBlocksFormulaInjection() {
        assertEquals("a,\"b,c\",\"say \"\"hi\"\"\",'=SUM(A1),'+1,\r\n", Csv.row(listOf("a", "b,c", "say \"hi\"", "=SUM(A1)", "+1", null)))
        assertEquals("\"line1\nline2\"\r\n", Csv.row(listOf("line1\nline2")))
    }

    @Test fun historyListsRecordedDataAndLabelsApprovedAi() {
        val at = Instant.parse("2026-03-01T10:00:00Z")
        val input = FhirExportInput("p", "MN-000007", "History Person", LocalDate.of(2000, 1, 1), Sex.MALE, null, null,
            listOf(FhirAllergy("a", "Penicillin", "Rash", "SEVERE", at)), emptyList(), emptyList(),
            listOf(FhirLab("l", "Haemoglobin", "11.2", 11.2, "g/dL", 13.0, 17.0, LocalDate.of(2026, 3, 1))),
            listOf(FhirMedication("m", "Amoxil", "amoxicillin", "500 mg", true, null)))
        val lines = PatientHistoryDocument.lines(input, listOf(HistoryConsultation(at, "Dr A", "Cough", "Viral URTI", "Fluids", listOf("URTI (confirmed)"))), emptyList(), at, "Clinic")
        val text = lines.joinToString("\n") { it.first }
        assertTrue(text.contains("History Person · MN-000007"))
        assertTrue(text.contains("• Penicillin (severe): Rash"))
        assertTrue(text.contains("Haemoglobin: 11.2 g/dL (laboratory reference 13–17)"))
        assertTrue(text.contains("Medical conditions\nNone recorded."))
        assertFalse(text.contains("AI-generated"))
        val withAi = PatientHistoryDocument.lines(input, emptyList(), listOf(HistorySummary(at, "Dr A", "Stable.")), at, null).joinToString("\n") { it.first }
        assertTrue(withAi.contains("approved by Dr A · AI-generated"))
    }

    @Test fun manifestVerificationRejectsAnyMismatch() {
        val db = BackupManifest.Entry(BackupManifest.DATABASE, "aa", 10)
        val doc = BackupManifest.Entry("documents/d1", "bb", 5)
        val json = BackupManifest.write(Instant.parse("2026-01-01T00:00:00Z"), 10, 3, listOf(db, doc))
        val ok = BackupManifest.verify(json, mapOf(db.name to db, doc.name to doc), 10)
        assertEquals(3, ok.patients); assertEquals(1, ok.documents); assertEquals(10, ok.databaseVersion)
        fun bad(actual: Map<String, BackupManifest.Entry>, current: Int = 10, ex: Class<*> = BackupCorruptedException::class.java) {
            try { BackupManifest.verify(json, actual, current); fail() } catch (e: Exception) { assertTrue("got $e", ex.isInstance(e)) }
        }
        bad(mapOf(db.name to db))
        bad(mapOf(db.name to db, doc.name to doc.copy(sha256 = "cc")))
        bad(mapOf(db.name to db, doc.name to doc, "documents/x" to doc))
        bad(mapOf(db.name to db, doc.name to doc), current = 9, ex = ValidationException::class.java)
    }
}
