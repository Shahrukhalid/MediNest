package com.medinest.professional.feature.documents

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.DocumentRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.files.PageRenderer
import com.medinest.professional.core.files.PdfPages
import com.medinest.professional.core.model.DocumentAnnotation
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.DocumentPageText
import com.medinest.professional.core.model.LabMath
import com.medinest.professional.core.model.LabReport
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.LabResult
import com.medinest.professional.core.model.MedicalDocument
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.FileTooLargeException
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.patients.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

private fun <T> Flow<T>.load(vm: ViewModel, msg: String): StateFlow<LoadState<T>> =
    map<T, LoadState<T>> { LoadState.Ready(it) }
        .catch { emit(LoadState.Error(msg)) }
        .stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
    block(); null
} catch (e: CancellationException) { throw e } catch (e: FileTooLargeException) {
    FormError(null, "The file is larger than 25 MB.")
} catch (e: Exception) { e.toFormError() }

data class DocFilter(val category: DocumentCategory? = null, val query: String = "")

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PatientDocumentsViewModel @Inject constructor(
    private val repo: DocumentRepository,
    @ApplicationContext private val context: Context,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canView = s?.has(Permission.VIEW_DOCUMENTS) == true
    val canUpload = s?.has(Permission.UPLOAD_DOCUMENTS) == true
    val canSeeLabs = s?.has(Permission.VIEW_CLINICAL_NOTES) == true
    val canEnterLabs = canSeeLabs && (s?.has(Permission.WRITE_CLINICAL_NOTES) == true || s?.has(Permission.RECORD_VITALS) == true)

    private val _filter = MutableStateFlow(DocFilter())
    val filter: StateFlow<DocFilter> = _filter.asStateFlow()
    val documents: StateFlow<LoadState<List<MedicalDocument>>> =
        (if (canView) _filter.flatMapLatest { repo.observeDocuments(patientId, it.category, it.query) } else flowOf(emptyList()))
            .load(this, "Could not load documents.")
    val labReports: StateFlow<LoadState<List<LabReport>>> =
        (if (canSeeLabs) repo.observeLabReports(patientId) else flowOf(emptyList())).load(this, "Could not load lab reports.")

    private val _opened = MutableStateFlow<String?>(null)
    /** "doc:<id>" or "lab:<id>" to navigate to after an action. */
    val opened: StateFlow<String?> = _opened.asStateFlow()
    fun consumeOpened() { _opened.value = null }
    fun setFilter(t: DocFilter.() -> DocFilter) = _filter.update(t)

    fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private val cameraDir get() = java.io.File(context.cacheDir, "camera")

    /** A private file the camera app writes one photo into; removed after upload or cancel. */
    fun newCameraUri(): Uri {
        clearCamera()
        val f = java.io.File(cameraDir.apply { mkdirs() }, "capture-${System.currentTimeMillis()}.jpg")
        return androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".camera", f)
    }

    fun clearCamera() { cameraDir.listFiles()?.forEach { it.delete() } }

    suspend fun upload(uri: Uri, title: String, category: DocumentCategory, reportDate: LocalDate?, notes: String): FormError? = try { uploadInternal(uri, title, category, reportDate, notes) } finally { if (uri.authority == context.packageName + ".camera") clearCamera() }

    private suspend fun uploadInternal(uri: Uri, title: String, category: DocumentCategory, reportDate: LocalDate?, notes: String): FormError? = attempt {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val id = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                repo.import(patientId, input, mime, displayName(uri), title, category, reportDate, notes)
            } ?: throw java.io.IOException("The file could not be read")
        }
        _opened.value = "doc:$id"
    }

    private val _scanning = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** True while a scanned lab sheet is being read. */
    val scanning: kotlinx.coroutines.flow.StateFlow<Boolean> = _scanning

    /**
     * Scan a lab report in one step: store the photo, wait for its text (read on the phone), turn the rows into a
     * draft lab report and open it, where the values show against their ranges and can be explained in plain words.
     */
    suspend fun scanLabReport(uri: Uri): FormError? {
        _scanning.value = true
        return try {
            attempt {
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                val today = LocalDate.now()
                val docId = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        repo.import(patientId, input, mime, displayName(uri), context.getString(com.medinest.professional.R.string.scan_lab_title), DocumentCategory.LAB_BLOOD, today, "")
                    } ?: throw java.io.IOException("The photo could not be read")
                }
                // Text reading runs in the background; wait up to a minute, then open whatever was found.
                kotlinx.coroutines.withTimeoutOrNull(60_000) {
                    repo.observeDocument(docId).first { it == null || it.ocrStatus != com.medinest.professional.core.model.OcrStatus.PENDING }
                }
                _opened.value = "lab:" + repo.createLabReport(patientId, docId, today, null, DocumentCategory.LAB_BLOOD)
            }
        } finally {
            _scanning.value = false
            if (uri.authority == context.packageName + ".camera") clearCamera()
        }
    }

    suspend fun newLabReport(date: LocalDate, labName: String, category: DocumentCategory): FormError? = attempt {
        _opened.value = "lab:" + repo.createLabReport(patientId, null, date, labName, category)
    }
}

/** Holds one opened document. PDF pages are rendered on demand; the plaintext temp file is deleted when the screen closes. */
@HiltViewModel
class DocumentViewerViewModel @Inject constructor(
    private val repo: DocumentRepository,
    private val store: DocumentStore,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val documentId: String = checkNotNull(savedState.get<String>("documentId"))
    private val s = sessions.current()
    val canAnnotate = s?.has(Permission.UPLOAD_DOCUMENTS) == true || s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canUpload = s?.has(Permission.UPLOAD_DOCUMENTS) == true
    val canEnterLabs = s?.has(Permission.VIEW_CLINICAL_NOTES) == true &&
        (s.has(Permission.WRITE_CLINICAL_NOTES) || s.has(Permission.RECORD_VITALS))

    val document: StateFlow<LoadState<MedicalDocument?>> = repo.observeDocument(documentId).load(this, "Could not open this document.")
    val text: StateFlow<LoadState<List<DocumentPageText>>> = repo.observeText(documentId).load(this, "Could not load extracted text.")
    val annotations: StateFlow<LoadState<List<DocumentAnnotation>>> = repo.observeAnnotations(documentId).load(this, "Could not load notes.")

    sealed interface Content {
        data object Loading : Content
        data class Pdf(val pageCount: Int) : Content
        data class Image(val bitmap: Bitmap) : Content
        data class Failed(val message: String) : Content
    }

    private val _content = MutableStateFlow<Content>(Content.Loading)
    val content: StateFlow<Content> = _content.asStateFlow()
    private var pdf: PdfPages? = null

    private val _opened = MutableStateFlow<String?>(null)
    val openedLab: StateFlow<String?> = _opened.asStateFlow()
    fun consumeOpened() { _opened.value = null }

    init {
        viewModelScope.launch {
            _content.value = try {
                val d = repo.observeDocument(documentId).first() ?: error("missing")
                val bytes = repo.openOriginal(documentId)
                withContext(Dispatchers.IO) {
                    if (d.isPdf) store.openPdfPages(bytes).let { pdf = it; Content.Pdf(it.count) }
                    else PageRenderer.decodeImage(bytes, 2400)?.let { Content.Image(it) } ?: Content.Failed("This image could not be decoded.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Content.Failed(if (e is java.io.IOException) "The stored file failed its integrity check or could not be read." else "Could not open this document.")
            }
        }
    }

    suspend fun renderPage(index: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) { runCatching { pdf?.render(index, width) }.getOrNull() }

    suspend fun annotate(page: Int?, note: String) = attempt { repo.annotate(documentId, page, note) }
    fun retry() = viewModelScope.launch { attempt { repo.retryExtraction(documentId) } }

    suspend fun createLabReport(d: MedicalDocument): FormError? = attempt {
        _opened.value = repo.createLabReport(d.patientId, d.id, d.reportDate ?: LocalDate.now(), null, d.category)
    }

    override fun onCleared() {
        pdf?.close()
        pdf = null
    }
}

data class LabEditor(
    val rows: List<LabResult> = emptyList(),
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val error: FormError? = null,
    val info: String? = null,
)

@HiltViewModel
class LabReportViewModel @Inject constructor(
    private val repo: DocumentRepository,
    private val ai: com.medinest.professional.core.data.AiRepository,
    private val copilot: com.medinest.professional.core.data.CopilotScheduler,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val reportId: String = checkNotNull(savedState.get<String>("reportId"))
    private val s = sessions.current()
    val canEnter = s?.has(Permission.VIEW_CLINICAL_NOTES) == true && (s.has(Permission.WRITE_CLINICAL_NOTES) || s.has(Permission.RECORD_VITALS))

    val report: StateFlow<LoadState<LabReport?>> = repo.observeLabReport(reportId).load(this, "Could not open this lab report.")
    private val _editor = MutableStateFlow(LabEditor())
    val editor: StateFlow<LabEditor> = _editor.asStateFlow()
    private val _previous = MutableStateFlow<Map<String, Pair<LabResult, LocalDate>>>(emptyMap())
    val previous: StateFlow<Map<String, Pair<LabResult, LocalDate>>> = _previous.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                _editor.update { it.copy(rows = repo.observeResults(reportId).first(), loaded = true) }
                _previous.value = repo.previousResults(reportId)
            }.onFailure { if (it is CancellationException) throw it; _editor.update { e -> e.copy(loaded = true, error = it.toFormError()) } }
        }
    }

    /** Change versus the previous verified value of the same test, computed by application code. */
    fun change(row: LabResult): LabMath.Change? =
        _previous.value[NameMatching.normalize(row.testName)]?.let { LabMath.change(row, it.first, it.second) }

    fun edit(i: Int, t: LabResult.() -> LabResult) = _editor.update { e -> e.copy(rows = e.rows.mapIndexed { j, r -> if (j == i) r.t() else r }, error = null, info = null) }
    fun addRow() = _editor.update { it.copy(rows = it.rows + LabResult()) }
    fun removeRow(i: Int) = _editor.update { it.copy(rows = it.rows.filterIndexed { j, _ -> j != i }) }

    fun save(verify: Boolean) {
        if (_editor.value.saving) return
        _editor.update { it.copy(saving = true, error = null, info = null) }
        viewModelScope.launch {
            val e = attempt { repo.saveResults(reportId, _editor.value.rows, verify) }
            _editor.update { it.copy(saving = false, error = e, info = if (e == null) (if (verify) "Report verified" else "Draft saved") else null) }
            if (e == null) _editor.update { it.copy(rows = repo.observeResults(reportId).first()) }
            if (e == null && verify) copilot.kick()
        }
    }

    fun isVerified(r: LabReport?) = r?.status == LabReportStatus.VERIFIED

    // ----- AI explanation of the verified report (draft until a clinician approves) -----
    val canUseAi = s?.has(Permission.USE_AI) == true && s.has(Permission.VIEW_CLINICAL_NOTES)
    val canReview = s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val analyses: StateFlow<List<com.medinest.professional.core.model.AiAnalysis>> =
        (if (s?.has(Permission.VIEW_CLINICAL_NOTES) == true) ai.observeLabAnalyses(reportId) else flowOf(emptyList()))
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _ai = MutableStateFlow(LabAiState())
    val aiState: StateFlow<LabAiState> = _ai.asStateFlow()
    private var aiJob: kotlinx.coroutines.Job? = null

    fun explain() {
        if (_ai.value.busy) return
        aiJob = viewModelScope.launch {
            _ai.value = LabAiState(busy = true)
            try {
                ai.explainLabReport(reportId).collect { ev ->
                    if (ev is com.medinest.professional.core.model.AiEvent.Delta) _ai.update { it.copy(streaming = it.streaming + ev.text) }
                }
                _ai.value = LabAiState(info = "AI explanation saved as a draft for clinician review")
            } catch (e: CancellationException) {
                _ai.value = LabAiState(info = "Stopped. Nothing was saved."); throw e
            } catch (e: Exception) {
                _ai.value = LabAiState(error = (e as? com.medinest.professional.core.model.AiError)?.message ?: e.toFormError().message)
            }
        }
    }

    fun stopAi() { aiJob?.cancel() }

    fun review(id: String, approve: Boolean) = viewModelScope.launch {
        try { ai.review(id, approve) } catch (e: CancellationException) { throw e } catch (e: Exception) { _ai.update { it.copy(error = e.toFormError().message) } }
    }
}

data class LabAiState(val busy: Boolean = false, val streaming: String = "", val error: String? = null, val info: String? = null)
