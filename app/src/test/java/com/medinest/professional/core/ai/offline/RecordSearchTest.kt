package com.medinest.professional.core.ai.offline

import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.RecordChunkDao
import com.medinest.professional.core.database.entity.DocumentRow
import com.medinest.professional.core.database.entity.DocumentTextEntity
import com.medinest.professional.core.database.entity.MedicalDocumentEntity
import com.medinest.professional.core.database.entity.RecordChunkEntity
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RecordSearchTest {
    @Test fun chunksStayNearTheTargetSizeAndOverlap() {
        val text = (1..60).joinToString(" ") { "Sentence number $it describes a finding." }
        val parts = RecordText.chunk(text, size = 300, overlap = 60)
        assertTrue(parts.size > 3)
        assertTrue(parts.all { it.length <= 360 })
        assertTrue("passages overlap", parts[1].contains(parts[0].takeLast(20).trim().split(' ').last()))
        assertEquals(listOf("Short note."), RecordText.chunk("  Short   note.  "))
        assertTrue(RecordText.chunk("x".repeat(2000), size = 500, overlap = 50).all { it.length <= 500 })
    }

    @Test fun vectorsRoundTripAndCosine() {
        val v = floatArrayOf(0.5f, -1f, 2.25f)
        assertArrayEquals(v, RecordText.decode(RecordText.encode(v)), 0f)
        assertEquals(1.0, RecordText.cosine(v, v), 1e-9)
        assertEquals(0.0, RecordText.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-9)
    }

    @Test fun keywordRankingPrefersMatchingPassages() {
        val s = RecordText.keywordScores("metformin dose", listOf("Started metformin, dose 500 mg twice daily.", "Knee pain after a fall.", "Dose of paracetamol."))
        assertTrue(s[0] > s[2]); assertEquals(0.0, s[1], 0.0)
    }

    private class FakeChunks : RecordChunkDao {
        val rows = linkedMapOf<String, RecordChunkEntity>()
        override suspend fun forPatient(patientId: String) = rows.values.filter { it.patientId == patientId }
        override suspend fun upsert(chunks: List<RecordChunkEntity>) { chunks.forEach { rows[it.id] = it } }
        override suspend fun delete(ids: List<String>) { ids.forEach { rows.remove(it) } }
        override suspend fun clear() = rows.clear()
        override suspend fun count() = rows.size
    }

    /** Fake meaning space: dimension 0 = diabetes, 1 = injury. */
    private class FakeEmbedder(var installed: String?) : Embedder {
        var embedded = 0
        override fun installedModelId() = installed
        override suspend fun embed(texts: List<String>, query: Boolean): List<FloatArray> = texts.map { t ->
            if (!query) embedded++
            val l = t.lowercase()
            floatArrayOf(if ("glucose" in l || "diabet" in l || "hba1c" in l) 1f else 0f, if ("fracture" in l || "fall" in l) 1f else 0f) .let { if (it.all { x -> x == 0f }) floatArrayOf(0.1f, 0.1f) else it }
        }
    }

    private fun doc(id: String, title: String) = MedicalDocumentEntity(id, "p1", title, "LAB", "application/pdf", null, 1, "h", "/x", null, 1, "DONE", null, false, 0, null)

    private fun index(embedder: Embedder, chunks: FakeChunks, texts: MutableMap<String, String>): RecordIndex {
        val clinical = mockk<ClinicalDao> { every { observeEncountersForPatient("p1") } returns flowOf(emptyList()) }
        val documents = mockk<DocumentDao> {
            every { observeForPatient("p1", null, null) } answers { flowOf(texts.keys.map { DocumentRow(doc(it, "Report $it"), null) }) }
            coEvery { text(any()) } answers { listOf(DocumentTextEntity(firstArg(), 1, texts.getValue(firstArg()), "OCR", 0)) }
        }
        return RecordIndex(chunks, clinical, documents, embedder, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
    }

    @Test fun semanticSearchFindsMeaningAndOnlyReEmbedsChangedText() = runTest {
        val texts = mutableMapOf("d1" to "HbA1c 8.1 percent, fasting glucose high.", "d2" to "X-ray shows wrist fracture after a fall.")
        val emb = FakeEmbedder("embeddinggemma-2"); val chunks = FakeChunks()
        val idx = index(emb, chunks, texts)
        val hits = idx.search("p1", "How is the diabetes control?", k = 1)
        assertEquals("Report d1", hits.single().label); assertTrue(hits.single().semantic)
        assertEquals(2, emb.embedded)
        idx.search("p1", "diabetes", k = 1); assertEquals("unchanged passages are not embedded again", 2, emb.embedded)
        texts["d2"] = "Wrist fracture healing well."
        idx.search("p1", "diabetes", k = 1); assertEquals(3, emb.embedded)
        texts.remove("d2"); idx.refresh("p1"); assertEquals(1, chunks.count())
    }

    @Test fun keywordFallbackWithoutEmbeddingModel() = runTest {
        val texts = mutableMapOf("d1" to "HbA1c 8.1 percent.", "d2" to "Wrist fracture after a fall.")
        val emb = FakeEmbedder(null)
        val hits = index(emb, FakeChunks(), texts).search("p1", "fracture", k = 2)
        assertEquals(listOf("Report d2"), hits.map { it.label }); assertFalse(hits.single().semantic); assertEquals(0, emb.embedded)
    }

    @Test fun promptNamesPassagesForCitation() {
        val p = RecordPrompt.render(listOf(Passage("Document", "CBC", "2026-01-02", "Hb 10.1", 0.9, true)))
        assertTrue(p.contains("[P1] Document: CBC (2026-01-02)")); assertTrue(p.contains("not sent anywhere"))
    }
}
