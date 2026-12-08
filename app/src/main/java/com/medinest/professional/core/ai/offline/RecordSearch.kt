package com.medinest.professional.core.ai.offline

import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.RecordChunkDao
import com.medinest.professional.core.database.entity.RecordChunkEntity
import com.medinest.professional.core.model.EncounterStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.sqrt

/** One record of a patient, as plain text, before it is split into passages. */
data class RecordSource(val kind: String, val id: String, val label: String, val date: String?, val text: String)

/** A passage found for a question. [score] is cosine similarity (semantic) or a keyword score. */
data class Passage(val kind: String, val label: String, val date: String?, val text: String, val score: Double, val semantic: Boolean)

/** Pure helpers, kept free of Android so they are unit-tested on the JVM. */
object RecordText {
    /** Splits on paragraph and sentence boundaries into passages of about [size] characters with a small overlap. */
    fun chunk(text: String, size: Int = 700, overlap: Int = 120): List<String> {
        val clean = text.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= size) return listOf(clean)
        val sentences = clean.split(Regex("(?<=[.!?])\\s+|\\n\\n"))
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (raw in sentences) {
            var s = raw.trim()
            while (s.length > size) { // a single very long sentence (e.g. OCR without punctuation)
                if (cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
                out += s.substring(0, size); s = s.substring(size - overlap)
            }
            if (cur.length + s.length + 1 > size && cur.isNotEmpty()) {
                out += cur.toString()
                val tail = cur.takeLast(overlap).toString()
                cur.clear(); cur.append(tail.substringAfter(' ', tail))
            }
            if (s.isNotEmpty()) { if (cur.isNotEmpty()) cur.append(' '); cur.append(s) }
        }
        if (cur.isNotBlank()) out += cur.toString()
        return out
    }

    fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    fun encode(v: FloatArray): ByteArray = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putFloat(it) } }.array()
    fun decode(b: ByteArray): FloatArray = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).let { bb -> FloatArray(b.size / 4) { bb.getFloat() } }

    fun cosine(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
    }

    private val STOP = setOf("the", "a", "an", "and", "or", "of", "to", "in", "on", "for", "with", "is", "was", "were", "be", "what", "which", "how", "did", "does", "do", "has", "have", "patient", "any")
    fun terms(s: String): List<String> = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in STOP }

    /** BM25 over the passages, used when no embedding model is installed. */
    fun keywordScores(query: String, passages: List<String>, k1: Double = 1.2, b: Double = 0.75): List<Double> {
        val q = terms(query).distinct()
        if (q.isEmpty() || passages.isEmpty()) return passages.map { 0.0 }
        val docs = passages.map { terms(it) }
        val avg = docs.map { it.size }.average().coerceAtLeast(1.0)
        val df = q.associateWith { t -> docs.count { t in it } }
        return docs.map { d ->
            q.sumOf { t ->
                val tf = d.count { it == t }.toDouble()
                if (tf == 0.0) 0.0 else {
                    val idf = ln(1 + (docs.size - df.getValue(t) + 0.5) / (df.getValue(t) + 0.5))
                    idf * tf * (k1 + 1) / (tf + k1 * (1 - b + b * d.size / avg))
                }
            }
        }
    }
}

/**
 * On-device search over one patient's own records (finalized consultations and document text). Passages are kept in
 * the encrypted database and refreshed when a record changes. With EmbeddingGemma installed the search is semantic;
 * otherwise it falls back to keyword (BM25) ranking. Nothing here sends data anywhere.
 */
@Singleton
class RecordIndex @Inject constructor(
    private val chunks: RecordChunkDao,
    private val clinical: ClinicalDao,
    private val documents: DocumentDao,
    private val embedder: Embedder,
    private val clock: Clock,
) {
    private val lock = Mutex()

    /** Callers must have checked that the user may access [patientId]. */
    suspend fun sources(patientId: String): List<RecordSource> {
        fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
        val consults = clinical.observeEncountersForPatient(patientId).first().map { it.e }.filter { it.status == EncounterStatus.FINALIZED.name }.map { e ->
            val body = listOf("Complaint" to e.chiefComplaint, "Symptoms" to e.symptoms, "Duration" to e.symptomDuration, "History" to e.relevantHistory,
                "Examination" to e.examinationFindings, "Assessment" to e.assessment, "Plan" to e.treatmentPlan, "Follow-up" to e.followUpInstructions, "Notes" to e.notes)
                .filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}: ${it.second}" }
            RecordSource("Consultation", e.id, e.chiefComplaint, day(e.encounterAt), body)
        }
        val docs = documents.observeForPatient(patientId, null, null).first().map { it.d }.filterNot { it.isArchived }.map { d ->
            val text = documents.text(d.id).joinToString("\n\n") { it.text }
            RecordSource("Document", d.id, d.title, d.reportDate?.let { LocalDate.ofEpochDay(it).toString() } ?: day(d.uploadedAt),
                listOfNotNull(d.notes?.takeIf { it.isNotBlank() }?.let { "Notes: $it" }, text.takeIf { it.isNotBlank() }).joinToString("\n\n"))
        }
        return (consults + docs).filter { it.text.isNotBlank() }
    }

    /** Brings the stored passages in line with the records; embeds only new or changed passages. Returns the passages. */
    suspend fun refresh(patientId: String): List<RecordChunkEntity> = lock.withLock {
        val modelId = embedder.installedModelId()
        val wanted = sources(patientId).flatMap { src ->
            RecordText.chunk(src.text).mapIndexed { i, t ->
                RecordChunkEntity("${src.kind}:${src.id}:$i", patientId, src.kind, src.id, src.label, src.date, i, t, RecordText.hash(t), null, null, clock.millis())
            }
        }
        val existing = chunks.forPatient(patientId).associateBy { it.id }
        val stale = existing.keys - wanted.map { it.id }.toSet()
        // Batches stay under SQLite's 999-parameter limit on older Android versions.
        stale.toList().chunked(500).forEach { chunks.delete(it) }
        val keep = mutableListOf<RecordChunkEntity>()
        val todo = mutableListOf<RecordChunkEntity>()
        for (w in wanted) {
            val old = existing[w.id]
            if (old != null && old.contentHash == w.contentHash && old.modelId == modelId) keep += old else todo += w
        }
        val fresh = if (modelId != null && todo.isNotEmpty()) {
            todo.chunked(16).flatMap { batch ->
                val vs = embedder.embed(batch.map { it.text }, query = false)
                batch.zip(vs) { c, v -> c.copy(vector = RecordText.encode(v), modelId = modelId) }
            }
        } else todo
        if (fresh.isNotEmpty()) chunks.upsert(fresh)
        keep + fresh
    }

    /** The [k] passages most relevant to [question]. */
    suspend fun search(patientId: String, question: String, k: Int = 4): List<Passage> {
        val all = refresh(patientId)
        if (all.isEmpty()) return emptyList()
        val modelId = embedder.installedModelId()
        val semantic = modelId != null && all.all { it.vector != null && it.modelId == modelId }
        val scores = if (semantic) {
            val q = embedder.embed(listOf(question), query = true).first()
            all.map { RecordText.cosine(q, RecordText.decode(it.vector!!)) }
        } else RecordText.keywordScores(question, all.map { "${it.sourceLabel}\n${it.text}" })
        return all.zip(scores).filter { it.second > 0.0 }.sortedByDescending { it.second }.take(k)
            .map { (c, s) -> Passage(c.sourceKind, c.sourceLabel, c.sourceDate, c.text, s, semantic) }
    }
}

/** How found passages are shown to the on-device model. Used only when the active provider keeps data on the phone. */
object RecordPrompt {
    fun render(passages: List<Passage>): String = buildString {
        append("Passages from this patient's own records, found by search on this phone. They are not sent anywhere. ")
        append("Use them only if relevant, cite them as [P1], [P2]…, and say when they do not answer the question.\n")
        passages.forEachIndexed { i, p -> append("\n[P${i + 1}] ${p.kind}: ${p.label}${p.date?.let { " ($it)" } ?: ""}\n${p.text}\n") }
    }
}
