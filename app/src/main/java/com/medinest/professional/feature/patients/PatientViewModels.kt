package com.medinest.professional.feature.patients

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Allergy
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.ConditionStatus
import com.medinest.professional.core.model.DoctorOption
import com.medinest.professional.core.model.DuplicateCandidate
import com.medinest.professional.core.model.EmergencyContact
import com.medinest.professional.core.model.MedicalCondition
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PatientFilter
import com.medinest.professional.core.model.PatientSummary
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.TimelineEntry
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}

private fun <T> kotlinx.coroutines.flow.Flow<T>.asLoadState(scope: kotlinx.coroutines.CoroutineScope, msg: String) =
    map<T, LoadState<T>> { LoadState.Ready(it) }
        .catch { e -> emit(LoadState.Error(if (e is com.medinest.professional.core.model.AccessDeniedException) e.toFormError().message else msg)) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class PatientDirectoryViewModel @Inject constructor(
    private val repo: PatientRepository,
    sessions: SessionManager,
    private val interop: com.medinest.professional.core.data.InteropRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {
    private val _receive = MutableStateFlow<String?>(null)
    /** Result of adding a family member from another phone. */
    val receiveMessage: StateFlow<String?> = _receive.asStateFlow()
    private val _received = MutableStateFlow<String?>(null)
    /** Member to open after a successful receive. */
    val received: StateFlow<String?> = _received.asStateFlow()

    fun consumeReceived() { _received.value = null }

    /** Opens a shared member file (password-protected) and adds or updates that person here. */
    fun receiveMember(uri: android.net.Uri, password: CharArray) = viewModelScope.launch {
        try {
            val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot open the file")).use { input ->
                    net.lingala.zip4j.io.inputstream.ZipInputStream(input, password).use { zip ->
                        zip.nextEntry ?: throw java.io.IOException("The file is empty")
                        String(zip.readBytes(), Charsets.UTF_8)
                    }
                }
            }
            val (id, n) = interop.receiveMember(json) { draft ->
                when (val r = repo.register(draft, confirmedNotDuplicate = true)) {
                    is com.medinest.professional.core.model.RegistrationResult.Created -> r.patient.id
                    else -> throw java.io.IOException("Could not add this person")
                }
            }
            _receive.value = "Added or updated, with $n new records."
            _received.value = id
        } catch (e: CancellationException) { throw e } catch (e: net.lingala.zip4j.exception.ZipException) {
            _receive.value = "Wrong password, or not a MediNest share file."
        } catch (e: Exception) { _receive.value = e.toFormError().message }
        finally { password.fill('\u0000') }
    }

    private val _filter = MutableStateFlow(PatientFilter())
    val filter: StateFlow<PatientFilter> = _filter.asStateFlow()
    val canRegister = sessions.current()?.has(Permission.EDIT_PATIENT_DEMOGRAPHICS) == true

    val results: StateFlow<LoadState<List<PatientSummary>>> = _filter
        .debounce(200)
        .flatMapLatest { f -> runCatching { repo.observeDirectory(f) }.getOrElse { e -> kotlinx.coroutines.flow.flow { throw e } } }
        .asLoadState(viewModelScope, "Could not load patients.")

    fun update(t: PatientFilter.() -> PatientFilter) = _filter.update(t)
    fun today() = repo.today()
}

data class PatientFormState(
    val patientId: String? = null,
    val loading: Boolean = false,
    val draft: PatientDraft = PatientDraft(),
    val doctors: List<DoctorOption> = emptyList(),
    val saving: Boolean = false,
    val error: FormError? = null,
    val duplicates: List<DuplicateCandidate> = emptyList(),
    val savedPatientId: String? = null,
)

@HiltViewModel
class PatientFormViewModel @Inject constructor(
    private val repo: PatientRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val editId: String? = savedState.get<String>("patientId")
    private val _state = MutableStateFlow(PatientFormState(patientId = editId, loading = editId != null))
    val state: StateFlow<PatientFormState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { repo.observeAssignableDoctors().first() }.onSuccess { d -> _state.update { it.copy(doctors = d) } }
        }
        if (editId != null) viewModelScope.launch {
            try {
                val p = repo.observePatient(editId).first() ?: error("missing")
                val c = repo.emergencyContact(editId)
                _state.update { it.copy(loading = false, draft = p.toDraft(c)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.toFormError()) }
            }
        }
    }

    fun edit(t: PatientDraft.() -> PatientDraft) = _state.update { it.copy(draft = it.draft.t(), error = null) }
    fun editContact(t: EmergencyContact.() -> EmergencyContact) = edit {
        copy(emergencyContact = (emergencyContact ?: EmergencyContact(null, "", null, null)).t())
    }
    fun dismissDuplicates() = _state.update { it.copy(duplicates = emptyList()) }

    fun submit(confirmedNotDuplicate: Boolean = false) {
        val st = _state.value
        if (st.saving) return
        _state.update { it.copy(saving = true, error = null, duplicates = emptyList()) }
        viewModelScope.launch {
            try {
                if (editId != null) {
                    repo.update(editId, st.draft)
                    _state.update { it.copy(saving = false, savedPatientId = editId) }
                } else when (val r = repo.register(st.draft, confirmedNotDuplicate)) {
                    is RegistrationResult.Created -> _state.update { it.copy(saving = false, savedPatientId = r.patient.id) }
                    is RegistrationResult.PossibleDuplicates -> _state.update { it.copy(saving = false, duplicates = r.candidates) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.toFormError()) }
            }
        }
    }
}

private fun Patient.toDraft(c: EmergencyContact?) = PatientDraft(
    fullName, dateOfBirth, sex, phone.orEmpty(), email.orEmpty(), address.orEmpty(), bloodGroup, responsibleStaffId, notes.orEmpty(), c, gestationalAgeWeeks,
)

@HiltViewModel
class PatientProfileViewModel @Inject constructor(
    private val repo: PatientRepository,
    private val appointmentRepo: com.medinest.professional.core.data.AppointmentRepository,
    private val ai: com.medinest.professional.core.data.AiRepository,
    private val interop: com.medinest.professional.core.data.InteropRepository,
    private val manage: com.medinest.professional.core.data.PatientManagementRepository,
    private val clinicalRepo: com.medinest.professional.core.data.ClinicalRepository,
    private val careRepo: com.medinest.professional.core.data.CareExpansionRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val activity: com.medinest.professional.core.data.ActivityRepository? = null,
    private val secrets: com.medinest.professional.core.data.SecretStore? = null,
    private val prescriptions: com.medinest.professional.core.data.PrescriptionRepository? = null,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val session = sessions.current()
    val canEdit = session?.has(Permission.EDIT_PATIENT_DEMOGRAPHICS) == true
    val canViewClinical = session?.has(Permission.VIEW_CLINICAL_NOTES) == true

    /** Latest recorded reading per vital type, straight from the patient's records (empty when none or not allowed). */
    val latestVitals: StateFlow<Map<com.medinest.professional.core.model.VitalType, com.medinest.professional.core.model.VitalReading>> =
        kotlinx.coroutines.flow.flow { emitAll(clinicalRepo.observeVitals(patientId)) }
            .map { l -> l.groupBy { it.type }.mapValues { (_, v) -> v.maxBy { it.measuredAt } } }
            .catch { emit(emptyMap()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val canRecordAllergy = session?.let { it.has(Permission.WRITE_CLINICAL_NOTES) || it.has(Permission.RECORD_VITALS) } == true
    val canWriteClinical = session?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canViewDocuments = session?.has(Permission.VIEW_DOCUMENTS) == true
    val canUploadDocuments = session?.has(Permission.UPLOAD_DOCUMENTS) == true

    val patient: StateFlow<LoadState<Patient?>> = repo.observePatient(patientId).asLoadState(viewModelScope, "Could not open this patient.")
    val allergies: StateFlow<LoadState<List<Allergy>>> =
        (if (canViewClinical) repo.observeAllergies(patientId) else flowOf(emptyList())).asLoadState(viewModelScope, "Could not load allergies.")
    val conditions: StateFlow<LoadState<List<MedicalCondition>>> =
        (if (canViewClinical) repo.observeConditions(patientId) else flowOf(emptyList())).asLoadState(viewModelScope, "Could not load conditions.")
    val timeline: StateFlow<LoadState<List<TimelineEntry>>> = repo.observeTimeline(patientId).asLoadState(viewModelScope, "Could not load history.")
    val canBook = session?.has(Permission.MANAGE_APPOINTMENTS) == true
    val canUseAi = session?.has(Permission.USE_AI) == true
    val appointments: StateFlow<LoadState<List<com.medinest.professional.core.model.Appointment>>> =
        kotlinx.coroutines.flow.flow { emitAll(appointmentRepo.observeForPatient(patientId)) }.asLoadState(viewModelScope, "Could not load appointments.")
    val canExportFhir = canViewClinical && session?.has(Permission.VIEW_PATIENT_DEMOGRAPHICS) == true
    val canImportFhir = (canWriteClinical || session?.has(Permission.RECORD_VITALS) == true)
    val dataProcessingConsent: StateFlow<Boolean?> = kotlinx.coroutines.flow.flow {
        emitAll(careRepo.observeDataProcessingConsent(patientId))
    }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setDataProcessingConsent(granted: Boolean) = act {
        careRepo.setConsent(patientId, com.medinest.professional.core.model.ConsentType.DATA_PROCESSING, granted)
    }
    /** Clinician-approved AI summaries, attached to the patient's clinical history. */
    val approvedAi: StateFlow<List<com.medinest.professional.core.model.AiAnalysis>> =
        (if (canViewClinical) ai.observeAnalyses(patientId) else flowOf(emptyList()))
            .map { l -> l.filter { it.status == com.medinest.professional.core.model.AnalysisStatus.APPROVED } }
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _info = MutableStateFlow<String?>(null)
    val info: StateFlow<String?> = _info.asStateFlow()

    private var exportPassword: CharArray? = null

    /** Holds the export password until the user has chosen where to save; cleared after the write or on cancel. */
    fun holdExportPassword(password: CharArray?) { exportPassword?.fill('\u0000'); exportPassword = password }

    /**
     * Writes an HL7 FHIR R4 bundle inside an AES-256 password-protected ZIP to a file the user chose.
     * Success is reported only after the bytes were written.
     */
    fun exportFhir(uri: android.net.Uri, entryName: String) = viewModelScope.launch {
        val pw = exportPassword
        try {
            if (pw == null) throw java.io.IOException("Enter the export password again")
            val json = interop.exportFhirBundle(patientId)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                (context.contentResolver.openOutputStream(uri, "w") ?: throw java.io.IOException("Cannot open file")).use {
                    com.medinest.professional.core.files.ProtectedExport.write(it, entryName, json.toByteArray(), pw)
                }
            }
            _info.value = "FHIR R4 bundle exported (password-protected)"
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
        finally { holdExportPassword(null) }
    }

    /**
     * Shares this member with another phone: their records as an HL7 FHIR bundle inside an AES-256 ZIP protected by
     * [password], handed to the share sheet. The other phone adds or updates the person; sending again later updates it.
     */
    fun shareMember(password: CharArray, ready: (java.io.File) -> Unit) = viewModelScope.launch {
        try {
            val json = interop.exportFhirBundle(patientId)
            val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                java.io.File(dir, "medinest-family-member.zip").also { out ->
                    out.outputStream().use { com.medinest.professional.core.files.ProtectedExport.write(it, "member.fhir.json", json.toByteArray(), password) }
                }
            }
            ready(f)
            _info.value = "Send the password separately (for example by phone call), not in the same message."
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
        finally { password.fill('\u0000') }
    }

    override fun onCleared() { holdExportPassword(null) }
    /** Imports an HL7 FHIR R4 Bundle into this patient chart after previewing/parsing. */
    fun importFhir(uri: android.net.Uri) = viewModelScope.launch {
        try {
            val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot open file")).bufferedReader().readText()
            }
            val res = interop.importFhirIntoPatient(patientId, json)
            _info.value = "FHIR imported: ${res.totalRecords} clinical items"
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
    }
    fun dismissInfo() { _info.value = null }

    // ----- Photo, archive and access (Phase 13) -----
    val canArchive = session?.has(Permission.MANAGE_CLINIC) == true
    private val _photo = MutableStateFlow<android.graphics.Bitmap?>(null)
    val photo: StateFlow<android.graphics.Bitmap?> = _photo.asStateFlow()
    private val _canManageAccess = MutableStateFlow(false)
    val canManageAccess: StateFlow<Boolean> = _canManageAccess.asStateFlow()
    val grants: StateFlow<List<com.medinest.professional.core.data.StaffRef>> = kotlinx.coroutines.flow.flow { if (manage.canManageAccess(patientId)) emitAll(manage.observeGrants(patientId)) else emit(emptyList()) }
        .catch { emit(emptyList()) }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    val doctors: StateFlow<List<com.medinest.professional.core.data.StaffRef>> = manage.observeDoctors()
        .catch { emit(emptyList()) }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun loadPhoto() = viewModelScope.launch {
        _photo.value = runCatching { manage.photo(patientId)?.let(com.medinest.professional.core.files.Images::decode) }.getOrNull()
    }

    fun setPhoto(uri: android.net.Uri?) = act {
        val bytes = uri?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.medinest.professional.core.files.Images.downscale(context, it, 512) } }
        manage.setPhoto(patientId, bytes)
        loadPhoto()
    }

    fun archive() = act { manage.setArchived(patientId, true); _info.value = "Patient archived. Restore from Settings → Archived patients." }
    fun grant(staffId: String) = act { manage.grant(patientId, staffId) }
    fun revoke(staffId: String) = act { manage.revoke(patientId, staffId) }

    /** Loads the patient history document; the screen hands it to the system print dialog (printer or Save as PDF). */
    fun printHistory(onReady: (List<Pair<String, Int>>) -> Unit) = viewModelScope.launch {
        try { onReady(interop.patientHistoryLines(patientId)) } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
    }

    /** "Can I take this?": concerns only (allergies, same medicine, same type); never a statement that it is safe. */
    suspend fun canITake(name: String): Result<com.medinest.professional.core.model.CanITake.Result> = runCatching {
        val lmp = runCatching { secrets?.get("lmp_$patientId") }.getOrNull()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        val pregnant = lmp?.let { com.medinest.professional.core.model.PregnancyGuide.status(it, java.time.LocalDate.now()) } != null
        (prescriptions ?: error("Not available")).canITake(patientId, name, pregnant)
    }.onFailure { if (it is CancellationException) throw it }

    /** Questions for the doctor, collected over time; kept encrypted on this phone only. One per line. */
    fun visitQuestions(): String = runCatching { secrets?.get("visitq_$patientId") }.getOrNull().orEmpty()

    fun saveVisitQuestions(text: String) { runCatching { secrets?.put("visitq_$patientId", text.trim().ifEmpty { null }) } }

    /** Visit summary (allergies, medicines and adherence, readings, out-of-range labs, the family's questions). */
    fun printVisitPrep(onReady: (List<Pair<String, Int>>) -> Unit) = viewModelScope.launch {
        try {
            val adherence = activity?.let { a -> runCatching { a.adherence(patientId, 30).first().adherencePercent }.getOrNull() }
            onReady(interop.visitPrepLines(patientId, adherence, visitQuestions().lines()))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
    }

    private val _zone = MutableStateFlow(java.time.ZoneId.systemDefault())
    val zone: StateFlow<java.time.ZoneId> = _zone.asStateFlow()

    private val _extra = MutableStateFlow<Pair<EmergencyContact?, String?>>(null to null)
    val contactAndDoctor: StateFlow<Pair<EmergencyContact?, String?>> = _extra.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        loadPhoto()
        viewModelScope.launch { _canManageAccess.value = runCatching { manage.canManageAccess(patientId) }.getOrDefault(false) }
        viewModelScope.launch {
            runCatching { _zone.value = appointmentRepo.clinicZone() }
            runCatching {
                repo.recordView(patientId)
                val p = repo.observePatient(patientId).first()
                _extra.value = repo.emergencyContact(patientId) to repo.staffName(p?.responsibleStaffId)
            }
        }
    }

    fun today() = repo.today()
    fun dismissMessage() { _message.value = null }

    fun addAllergy(substance: String, reaction: String, severity: AllergySeverity) = act { repo.addAllergy(patientId, substance, reaction, severity) }
    fun deactivateAllergy(id: String) = act { repo.deactivateAllergy(id) }
    fun addCondition(name: String, notes: String) = act { repo.addCondition(patientId, name, notes) }
    fun setCondition(id: String, status: ConditionStatus) = act { repo.setConditionStatus(id, status) }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { _message.value = e.toFormError().message }
        }
    }
}
