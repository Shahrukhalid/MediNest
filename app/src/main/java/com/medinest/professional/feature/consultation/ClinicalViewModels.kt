package com.medinest.professional.feature.consultation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ClinicalRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Amendment
import com.medinest.professional.core.model.Diagnosis
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.Encounter
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalReading
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.patients.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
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
import java.time.Instant
import javax.inject.Inject

private fun <T> Flow<T>.load(vm: ViewModel, msg: String): StateFlow<LoadState<T>> =
    map<T, LoadState<T>> { LoadState.Ready(it) }
        .catch { emit(LoadState.Error(msg)) }
        .stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

/** Consultations and vital-sign tabs on the patient profile. */
@HiltViewModel
class PatientClinicalViewModel @Inject constructor(
    private val repo: ClinicalRepository,
    private val patients: PatientRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canViewNotes = s?.has(Permission.VIEW_CLINICAL_NOTES) == true
    val canStart = s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canRecordVitals = s?.has(Permission.RECORD_VITALS) == true

    val encounters: StateFlow<LoadState<List<Encounter>>> = repo.observeEncounters(patientId).load(this, "Could not load consultations.")
    val vitals: StateFlow<LoadState<List<VitalReading>>> = repo.observeVitals(patientId).load(this, "Could not load vital signs.")

    private val _opened = MutableStateFlow<String?>(null)
    /** Set when a new consultation was created; the screen navigates to it and calls [consumeOpened]. */
    val opened: StateFlow<String?> = _opened.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun today() = patients.today()
    fun consumeOpened() { _opened.value = null }
    fun dismissMessage() { _message.value = null }

    fun startEncounter() = act { _opened.value = repo.startEncounter(patientId) }

    /** Returns an error message for the dialog, or null on success. */
    suspend fun recordVitals(inputs: List<VitalInput>, at: Instant, encounterId: String? = null): FormError? = try {
        repo.recordVitals(patientId, inputs, at, encounterId); null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError() }

    fun markVitalInError(id: String) = act { repo.markVitalInError(id) }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
        }
    }
}

data class EditorState(
    val content: EncounterContent = EncounterContent(),
    val loadedVersion: Int = -1,
    val amending: Boolean = false,
    val reason: String = "",
    val saving: Boolean = false,
    val error: FormError? = null,
    val info: String? = null,
)

@HiltViewModel
class ConsultationViewModel @Inject constructor(
    private val repo: ClinicalRepository,
    private val prescriptions: com.medinest.professional.core.data.PrescriptionRepository,
    private val documents: com.medinest.professional.core.data.DocumentRepository,
    private val patients: PatientRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val encounterId: String = checkNotNull(savedState.get<String>("encounterId"))
    private val session = sessions.current()
    val canWrite = session?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canRecordVitals = session?.has(Permission.RECORD_VITALS) == true
    val canPrescribe = session?.has(Permission.PRESCRIBE) == true
    val canViewDocs = session?.has(Permission.VIEW_DOCUMENTS) == true
    val canUploadDocs = session?.has(Permission.UPLOAD_DOCUMENTS) == true

    val linkedDocuments: StateFlow<List<com.medinest.professional.core.model.MedicalDocument>> =
        if (canViewDocs) documents.observeDocumentsForEncounter(encounterId).catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        else MutableStateFlow(emptyList())

    val linkedLabs: StateFlow<List<com.medinest.professional.core.model.LabReport>> =
        if (session?.has(Permission.VIEW_CLINICAL_NOTES) == true) documents.observeLabReportsForEncounter(encounterId).catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        else MutableStateFlow(emptyList())

    private val _openedPrescription = MutableStateFlow<String?>(null)
    val openedPrescription: StateFlow<String?> = _openedPrescription.asStateFlow()
    fun consumeOpenedPrescription() { _openedPrescription.value = null }
    fun prescribe(patientId: String) = run("") { _openedPrescription.value = prescriptions.createDraft(patientId, encounterId) }

    val encounter: StateFlow<LoadState<Encounter?>> = repo.observeEncounter(encounterId).load(this, "Could not open this consultation.")
    val diagnoses: StateFlow<LoadState<List<Diagnosis>>> = repo.observeDiagnoses(encounterId).load(this, "Could not load diagnoses.")
    val amendments: StateFlow<LoadState<List<Amendment>>> = repo.observeAmendments(encounterId).load(this, "Could not load amendments.")

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val patientDocuments: StateFlow<List<com.medinest.professional.core.model.MedicalDocument>> =
        if (canViewDocs) encounter.flatMapLatest { st ->
            val pid = (st as? LoadState.Ready)?.value?.patientId ?: return@flatMapLatest flowOf(emptyList())
            documents.observeDocuments(pid, null, "")
        }.catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        else MutableStateFlow(emptyList())

    fun linkDocument(documentId: String, link: Boolean) = run(if (link) "Document linked" else "Document unlinked") {
        documents.linkDocumentToEncounter(documentId, if (link) encounterId else null)
    }

    private val _patient = MutableStateFlow<Patient?>(null)
    val patient: StateFlow<Patient?> = _patient.asStateFlow()

    private val _editor = MutableStateFlow(EditorState())
    val editor: StateFlow<EditorState> = _editor.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                val e = repo.observeEncounter(encounterId).first() ?: return@runCatching
                _editor.update { it.copy(content = e.content, loadedVersion = e.version) }
                _patient.value = patients.observePatient(e.patientId).first()
            }
        }
    }

    fun isAuthor(e: Encounter) = session?.staffId == e.doctorId
    fun editable(e: Encounter) = (e.status == EncounterStatus.DRAFT && isAuthor(e)) || (_editor.value.amending && canWrite)

    fun edit(t: EncounterContent.() -> EncounterContent) = _editor.update { it.copy(content = it.content.t(), error = null, info = null) }
    fun editReason(r: String) = _editor.update { it.copy(reason = r, error = null) }

    fun startAmending(e: Encounter) = _editor.update { it.copy(amending = true, content = e.content, reason = "", info = null) }
    fun cancelAmending(e: Encounter) = _editor.update { it.copy(amending = false, content = e.content, reason = "", error = null) }

    fun saveDraft() = run("Draft saved") { repo.saveDraft(encounterId, _editor.value.content) }
    fun finalize() = run("Consultation finalized") { repo.finalize(encounterId, _editor.value.content) }
    fun saveAmendment() = run("Amendment saved") {
        repo.amend(encounterId, _editor.value.content, _editor.value.reason)
        _editor.update { it.copy(amending = false, reason = "") }
    }

    fun addDiagnosis(desc: String, code: String, certainty: DiagnosisCertainty, primary: Boolean, reason: String?) =
        run("Diagnosis added") { repo.addDiagnosis(encounterId, desc, code, certainty, primary, reason) }

    /** Records vitals linked to this consultation; returns the error to show, or null on success. */
    suspend fun recordVitals(patientId: String, inputs: List<VitalInput>, at: Instant): FormError? = try {
        repo.recordVitals(patientId, inputs, at, encounterId); null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError() }

    fun markDiagnosisInError(id: String, reason: String?) = run("Diagnosis marked as entered in error") { repo.markDiagnosisInError(id, reason) }

    private fun run(success: String, block: suspend () -> Unit) {
        if (_editor.value.saving) return
        _editor.update { it.copy(saving = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                block()
                _editor.update { it.copy(saving = false, info = success.ifEmpty { null }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _editor.update { it.copy(saving = false, error = e.toFormError()) }
            }
        }
    }
}
