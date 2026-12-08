package com.medinest.professional.core.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientQueries
import com.medinest.professional.core.database.entity.DocumentAnnotationEntity
import com.medinest.professional.core.database.entity.DocumentRow
import com.medinest.professional.core.database.entity.DocumentTextEntity
import com.medinest.professional.core.database.entity.LabReportEntity
import com.medinest.professional.core.database.entity.LabReportRow
import com.medinest.professional.core.database.entity.LabResultEntity
import com.medinest.professional.core.database.entity.MedicalDocumentEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.files.OcrEngine
import com.medinest.professional.core.files.PageRenderer
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DocumentAnnotation
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.DocumentPageText
import com.medinest.professional.core.model.LabReport
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.LabResult
import com.medinest.professional.core.model.LabTextParser
import com.medinest.professional.core.model.MedicalDocument
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.OcrStatus
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ResultSource
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules background text extraction; replaced by a direct call in tests. */
interface DocumentProcessingScheduler {
    fun schedule(documentId: String)
}

class WorkManagerScheduler @Inject constructor(@ApplicationContext private val context: Context) : DocumentProcessingScheduler {
    override fun schedule(documentId: String) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "extract-$documentId", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<TextExtractionWorker>().setInputData(workDataOf("documentId" to documentId)).build(),
        )
    }
}

@HiltWorker
class TextExtractionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val processor: DocumentProcessor,
    private val copilot: CopilotScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("documentId") ?: return Result.failure()
        processor.extractText(id)
        copilot.kick() // the copilot checks its own settings; this only asks it to look for new reports
        return Result.success()
    }
}

/**
 * Runs without a user session (background work), so it only ever reads the stored original and writes extracted text
 * and processing status. Originals are never changed. OCR runs on-device.
 */
@Singleton
class DocumentProcessor @Inject constructor(
    private val dao: DocumentDao,
    private val store: DocumentStore,
    private val ocr: OcrEngine,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    suspend fun extractText(documentId: String) {
        val d = dao.get(documentId) ?: return
        if (d.ocrStatus == OcrStatus.DONE.name || d.ocrStatus == OcrStatus.NOT_APPLICABLE.name) return
        // One page at a time (render, read, free) so long PDFs never hold every page in memory. A cancelled job
        // (WorkManager stopping the worker) is rethrown, so it is retried later instead of being marked failed.
        val result = try {
            kotlin.Result.success(withContext(Dispatchers.Default) {
                val bytes = store.read(d.storagePath, d.sha256)
                when {
                    d.mimeType == "application/pdf" -> store.openPdfPages(bytes).use { pdf ->
                        (0 until minOf(pdf.count, PageRenderer.MAX_PAGES)).map { i ->
                            val b = pdf.render(i, 1600)
                            try { (i + 1) to ocr.recognize(b) } finally { b.recycle() }
                        }
                    }
                    d.mimeType.startsWith("image/") -> listOfNotNull(PageRenderer.decodeImage(bytes, 2400)).map { b ->
                        try { 1 to ocr.recognize(b) } finally { b.recycle() }
                    }
                    else -> emptyList()
                }
            })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { kotlin.Result.failure(e) }
        val now = clock.millis()
        result.onSuccess { pages ->
            pages.forEach { (page, text) -> dao.upsertText(DocumentTextEntity(d.id, page, text, "OCR", now)) }
            dao.update(d.copy(ocrStatus = OcrStatus.DONE.name, pageCount = d.pageCount ?: pages.size))
            audit.log(null, "DOCUMENT_TEXT_EXTRACTED", "patient", d.patientId)
        }.onFailure {
            dao.update(d.copy(ocrStatus = OcrStatus.FAILED.name))
            audit.log(null, "DOCUMENT_TEXT_FAILED", "patient", d.patientId)
        }
    }
}

/** Patient documents and laboratory reports, with per-call permission and patient-access checks. */
@Singleton
class DocumentRepository @Inject constructor(
    private val dao: DocumentDao,
    private val patients: PatientDao,
    private val store: DocumentStore,
    private val scheduler: DocumentProcessingScheduler,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Pair<Session, PatientEntity> {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s to p
    }

    private suspend fun requireDoc(id: String, vararg anyOf: Permission): Triple<Session, PatientEntity, MedicalDocumentEntity> {
        val d = dao.get(id) ?: throw ConflictException("Document not found")
        val (s, p) = requirePatient(d.patientId, *anyOf)
        return Triple(s, p, d)
    }

    // ---------- Documents ----------

    suspend fun import(
        patientId: String, input: InputStream, mimeType: String, originalName: String?, title: String,
        category: DocumentCategory, reportDate: LocalDate?, notes: String?, encounterId: String? = null,
    ): String {
        val (s, p) = requirePatient(patientId, Permission.UPLOAD_DOCUMENTS)
        if (p.isArchived) throw ConflictException("Patient is archived")
        if (encounterId != null && dao.encounterPatientId(encounterId) != p.id) {
            throw ValidationException("encounterId", "Consultation does not belong to this patient")
        }
        if (mimeType != "application/pdf" && mimeType !in IMAGE_TYPES) throw ValidationException("file", "Only PDF, JPEG, PNG or WebP files are supported")
        val t = Validators.requireName("title", title)
        if (reportDate != null && reportDate.isAfter(LocalDate.now(clock).plusDays(1))) throw ValidationException("reportDate", "Cannot be in the future")
        val stored = withContext(Dispatchers.IO) { store.save(input) }
        val pageCount = if (mimeType == "application/pdf") {
            runCatching { withContext(Dispatchers.IO) { store.withPlainTempFile(store.read(stored.path, stored.sha256)) { PageRenderer.pdfPageCount(it) } } }
                .getOrElse { store.rawFile(stored.path).delete(); throw ValidationException("file", "This PDF could not be opened") }
        } else 1
        val id = UUID.randomUUID().toString()
        try { tx.run {
            dao.insert(
                MedicalDocumentEntity(
                    id, p.id, t, category.name, mimeType, originalName?.take(200), stored.sizeBytes, stored.sha256, stored.path,
                    reportDate?.toEpochDay(), pageCount, OcrStatus.PENDING.name, Validators.optionalText(notes), false, clock.millis(), s.staffId,
                    encounterId = encounterId,
                ),
            )
            audit.log(s.staffId, "DOCUMENT_UPLOADED", "patient", p.id)
        } } catch (e: Exception) {
            // The record was not saved: remove the encrypted file so it is not left orphaned on disk.
            store.rawFile(stored.path).delete()
            throw e
        }
        scheduler.schedule(id)
        return id
    }

    fun observeDocumentsForEncounter(encounterId: String): Flow<List<MedicalDocument>> = flow {
        val pid = dao.encounterPatientId(encounterId) ?: throw ConflictException("Consultation not found")
        requirePatient(pid, Permission.VIEW_DOCUMENTS)
        emitAll(dao.observeForEncounter(encounterId).map { l -> l.map { it.toModel() } })
    }

    suspend fun linkDocumentToEncounter(documentId: String, encounterId: String?) {
        val (s, p, d) = requireDoc(documentId, Permission.UPLOAD_DOCUMENTS, Permission.WRITE_CLINICAL_NOTES)
        if (encounterId != null && dao.encounterPatientId(encounterId) != p.id) {
            throw ValidationException("encounterId", "Consultation does not belong to this patient")
        }
        tx.run {
            dao.update(d.copy(encounterId = encounterId))
            audit.log(s.staffId, "DOCUMENT_LINKED_TO_ENCOUNTER", "patient", p.id)
        }
    }

    fun observeDocuments(patientId: String, category: DocumentCategory?, query: String): Flow<List<MedicalDocument>> = flow {
        requirePatient(patientId, Permission.VIEW_DOCUMENTS)
        val q = query.trim().takeIf { it.length >= 2 }?.let { "%" + PatientQueries.escapeLike(it) + "%" }
        emitAll(dao.observeForPatient(patientId, category?.name, q).map { l -> l.map { it.toModel() } })
    }

    fun observeDocument(id: String): Flow<MedicalDocument?> = flow {
        requireDoc(id, Permission.VIEW_DOCUMENTS)
        emitAll(dao.observe(id).map { it?.toModel() })
    }

    /** Returns the verified original bytes. Every opening is audited. */
    suspend fun openOriginal(id: String): ByteArray {
        val (s, p, d) = requireDoc(id, Permission.VIEW_DOCUMENTS)
        val bytes = withContext(Dispatchers.IO) { store.read(d.storagePath, d.sha256) }
        audit.log(s.staffId, "DOCUMENT_OPENED", "patient", p.id)
        return bytes
    }

    fun observeText(id: String): Flow<List<DocumentPageText>> = flow {
        requireDoc(id, Permission.VIEW_DOCUMENTS)
        emitAll(dao.observeText(id).map { l -> l.map { DocumentPageText(it.page, it.text, it.method) } })
    }

    suspend fun retryExtraction(id: String) {
        val (_, _, d) = requireDoc(id, Permission.UPLOAD_DOCUMENTS)
        dao.update(d.copy(ocrStatus = OcrStatus.PENDING.name))
        scheduler.schedule(id)
    }

    fun observeAnnotations(id: String): Flow<List<DocumentAnnotation>> = flow {
        requireDoc(id, Permission.VIEW_DOCUMENTS)
        emitAll(dao.observeAnnotations(id).map { l -> l.map { DocumentAnnotation(it.a.id, it.a.page, it.a.note, Instant.ofEpochMilli(it.a.createdAt), it.byName) } })
    }

    /** Annotations are separate records; the original document is never altered. */
    suspend fun annotate(id: String, page: Int?, note: String) {
        val (s, p, d) = requireDoc(id, Permission.VIEW_DOCUMENTS)
        if (!s.has(Permission.UPLOAD_DOCUMENTS) && !s.has(Permission.WRITE_CLINICAL_NOTES)) throw AccessDeniedException(Permission.UPLOAD_DOCUMENTS)
        val n = Validators.optionalText(note, 1000) ?: throw ValidationException("note", "Required")
        tx.run {
            dao.insertAnnotation(DocumentAnnotationEntity(UUID.randomUUID().toString(), d.id, page, n, clock.millis(), s.staffId))
            audit.log(s.staffId, "DOCUMENT_ANNOTATED", "patient", p.id)
        }
    }

    // ---------- Laboratory reports ----------
    // Viewing needs clinical access; entering and verifying values is for doctors and nurses.

    private fun requireLabEntry(s: Session) {
        if (!s.has(Permission.VIEW_CLINICAL_NOTES) || !(s.has(Permission.WRITE_CLINICAL_NOTES) || s.has(Permission.RECORD_VITALS))) {
            throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        }
    }

    /** Creates a draft report. When [documentId] has extracted text, candidate rows are pre-filled for verification. */
    suspend fun createLabReport(
        patientId: String,
        documentId: String?,
        reportDate: LocalDate,
        labName: String?,
        category: DocumentCategory,
        encounterId: String? = null,
    ): String {
        val (s, p) = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        requireLabEntry(s)
        val doc = documentId?.let { dao.get(it)?.takeIf { d -> d.patientId == p.id } ?: throw ConflictException("Document not found") }
        val resolvedEncounterId = encounterId ?: doc?.encounterId
        if (resolvedEncounterId != null && dao.encounterPatientId(resolvedEncounterId) != p.id) {
            throw ValidationException("encounterId", "Consultation does not belong to this patient")
        }
        val id = UUID.randomUUID().toString()
        val candidates = doc?.let { d -> dao.text(d.id).flatMap { LabTextParser.parse(it.text, it.page) } }.orEmpty()
        tx.run {
            dao.insertReport(
                LabReportEntity(id, p.id, doc?.id, reportDate.toEpochDay(), Validators.optionalText(labName, 120), category.name,
                    LabReportStatus.DRAFT.name, null, null, clock.millis(), s.staffId, resolvedEncounterId),
            )
            candidates.forEachIndexed { i, r -> dao.insertResult(r.toEntity(id, i)) }
            audit.log(s.staffId, "LAB_REPORT_STARTED", "patient", p.id)
        }
        return id
    }

    fun observeLabReportsForEncounter(encounterId: String): Flow<List<LabReport>> = flow {
        val pid = dao.encounterPatientId(encounterId) ?: throw ConflictException("Consultation not found")
        requirePatient(pid, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeReportsForEncounter(encounterId).map { l -> l.map { it.toModel() } })
    }

    fun observeLabReports(patientId: String): Flow<List<LabReport>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeReports(patientId).map { l -> l.map { it.toModel() } })
    }

    fun observeLabReport(id: String): Flow<LabReport?> = flow {
        val r = dao.getReport(id) ?: throw ConflictException("Report not found")
        requirePatient(r.patientId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeReport(id).map { it?.toModel() })
    }

    fun observeResults(id: String): Flow<List<LabResult>> = flow {
        val r = dao.getReport(id) ?: throw ConflictException("Report not found")
        requirePatient(r.patientId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeResults(id).map { l -> l.map { it.toModel() } })
    }

    /**
     * Saves the reviewed rows. With [verify] the report becomes VERIFIED and immutable; values are stored exactly as
     * confirmed by the user. Rows without a test name or value are rejected rather than guessed.
     */
    suspend fun saveResults(reportId: String, rows: List<LabResult>, verify: Boolean) {
        val r = dao.getReport(reportId) ?: throw ConflictException("Report not found")
        val (s, p) = requirePatient(r.patientId, Permission.VIEW_CLINICAL_NOTES)
        requireLabEntry(s)
        if (r.status == LabReportStatus.VERIFIED.name) throw ConflictException("Verified reports cannot be changed")
        rows.forEachIndexed { i, row ->
            if (row.testName.isBlank()) throw ValidationException("row$i", "Row ${i + 1}: test name is required")
            if (row.valueText.isBlank()) throw ValidationException("row$i", "Row ${i + 1}: value is required")
            if (row.refLow != null && row.refHigh != null && row.refLow > row.refHigh) throw ValidationException("row$i", "Row ${i + 1}: reference range is reversed")
        }
        if (verify && rows.isEmpty()) throw ValidationException("rows", "Add at least one result before verifying")
        val now = clock.millis()
        tx.run {
            dao.deleteDraftResults(r.id)
            rows.forEachIndexed { i, row ->
                val cleaned = row.copy(
                    testName = row.testName.trim(), valueText = row.valueText.trim(), unit = row.unit.trim(),
                    valueNum = row.valueText.trim().replace(',', '.').trimStart('<', '>').toDoubleOrNull(),
                )
                dao.insertResult(cleaned.toEntity(r.id, i))
            }
            if (verify) dao.updateReport(r.copy(status = LabReportStatus.VERIFIED.name, verifiedAt = now, verifiedBy = s.staffId))
            audit.log(s.staffId, if (verify) "LAB_REPORT_VERIFIED" else "LAB_REPORT_SAVED", "patient", p.id)
        }
    }

    /** Previous verified value per test (same normalized name), for numerical comparison by `LabMath.change`. */
    suspend fun previousResults(reportId: String): Map<String, Pair<LabResult, LocalDate>> {
        val r = dao.getReport(reportId) ?: throw ConflictException("Report not found")
        requirePatient(r.patientId, Permission.VIEW_CLINICAL_NOTES)
        return dao.previousVerified(r.patientId, r.id, r.reportDate)
            .groupBy { it.res.testNameNormalized }
            .mapValues { (_, rows) -> rows.first().let { it.res.toModel() to LocalDate.ofEpochDay(it.reportDate) } }
    }

    companion object {
        val IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}

private fun DocumentRow.toModel() = MedicalDocument(
    d.id, d.patientId, d.title, runCatching { DocumentCategory.valueOf(d.category) }.getOrDefault(DocumentCategory.OTHER), d.mimeType,
    d.originalName, d.sizeBytes, d.sha256, d.reportDate?.let { LocalDate.ofEpochDay(it) }, Instant.ofEpochMilli(d.uploadedAt), byName,
    d.pageCount, OcrStatus.valueOf(d.ocrStatus), d.notes, d.encounterId,
)

private fun LabReportRow.toModel() = LabReport(
    r.id, r.patientId, r.documentId, LocalDate.ofEpochDay(r.reportDate), r.labName,
    runCatching { DocumentCategory.valueOf(r.category) }.getOrDefault(DocumentCategory.OTHER),
    LabReportStatus.valueOf(r.status), r.verifiedAt?.let { Instant.ofEpochMilli(it) }, byName, r.encounterId,
)

private fun LabResult.toEntity(reportId: String, position: Int) = LabResultEntity(
    UUID.randomUUID().toString(), reportId, position, testName, NameMatching.normalize(testName), valueText, valueNum, unit,
    refLow, refHigh, refText, labFlag, source.name, sourcePage, rawLine,
)

private fun LabResultEntity.toModel() = LabResult(
    id, testName, valueText, valueNum, unit, refLow, refHigh, refText, labFlag, ResultSource.valueOf(source), sourcePage, rawLine,
)

