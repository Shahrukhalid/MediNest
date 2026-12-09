package com.medinest.professional.feature.prescription

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ActivityRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.data.PrescriptionPrintData
import com.medinest.professional.core.data.PrescriptionRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.AdherenceSummary
import com.medinest.professional.core.model.Allergy
import com.medinest.professional.core.model.CatalogMedicine
import com.medinest.professional.core.model.DailyAdherencePoint
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.MealRelation
import com.medinest.professional.core.model.MedForm
import com.medinest.professional.core.model.MedicationReminder
import com.medinest.professional.core.model.MedicationScheduleType
import com.medinest.professional.core.model.MedicationSource
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientMedication
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Prescription
import com.medinest.professional.core.model.PrescriptionItem
import com.medinest.professional.core.model.PrescriptionItemInput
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
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun <T> Flow<T>.load(vm: ViewModel, msg: String): StateFlow<LoadState<T>> =
    map<T, LoadState<T>> { LoadState.Ready(it) }
        .catch { emit(LoadState.Error(msg)) }
        .stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

/** Runs [block]; returns null on success or the user-facing error. Never reports success for a failed write. */
private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
    block(); null
} catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError() }

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class PatientMedicationsViewModel @Inject constructor(
    private val repo: PrescriptionRepository,
    private val activityRepo: ActivityRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canPrescribe = s?.has(Permission.PRESCRIBE) == true
    val canViewPrescriptions = s?.has(Permission.VIEW_CLINICAL_NOTES) == true
    val canRecordExternal = s?.let { it.has(Permission.WRITE_CLINICAL_NOTES) || it.has(Permission.RECORD_VITALS) } == true
    val canLogDose = s?.let { it.has(Permission.PRESCRIBE) || it.has(Permission.RECORD_VITALS) } == true

    val medications: StateFlow<LoadState<List<PatientMedication>>> = repo.observePatientMedications(patientId).load(this, "Could not load medications.")
    val prescriptions: StateFlow<LoadState<List<Prescription>>> =
        (if (canViewPrescriptions) repo.observePrescriptions(patientId) else flowOf(emptyList())).load(this, "Could not load prescriptions.")

    private val _selectedDate = MutableStateFlow(java.time.LocalDate.now())
    val selectedDate: StateFlow<java.time.LocalDate> = _selectedDate.asStateFlow()

    val scheduleSlots: StateFlow<List<DoseSlot>> = _selectedDate.flatMapLatest { d ->
        activityRepo.slotsForDate(patientId, d)
    }.catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reminders: StateFlow<List<MedicationReminder>> = activityRepo.reminders(patientId)
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val adherence7d: StateFlow<AdherenceSummary?> = activityRepo.adherence(patientId, 7)
        .map<AdherenceSummary, AdherenceSummary?> { it }
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Days of supply left per medicine id (only medicines with a count and reminders). */
    val supplyDays: StateFlow<Map<String, Int>> = activityRepo.observeSupplyDays(patientId)
        .catch { emit(emptyMap()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val adherence30d: StateFlow<AdherenceSummary?> = activityRepo.adherence(patientId, 30)
        .map<AdherenceSummary, AdherenceSummary?> { it }
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val dailyAdherence: StateFlow<List<DailyAdherencePoint>> = activityRepo.dailyAdherence(patientId, 7)
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _opened = MutableStateFlow<String?>(null)
    val opened: StateFlow<String?> = _opened.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun consumeOpened() { _opened.value = null }
    fun dismiss() { _message.value = null }
    fun selectDate(date: java.time.LocalDate) { _selectedDate.value = date }

    fun newPrescription() = viewModelScope.launch {
        attempt { _opened.value = repo.createDraft(patientId, null) }?.let { _message.value = it.message }
    }

    fun recordDose(slot: DoseSlot, outcome: DoseOutcome) = viewModelScope.launch {
        attempt { activityRepo.recordDoseOutcome(slot, patientId, outcome) }?.let { _message.value = it.message }
    }

    suspend fun saveReminderSchedule(
        medicationId: String,
        times: List<java.time.LocalTime>,
        scheduleType: MedicationScheduleType,
        daysOfWeek: Set<java.time.DayOfWeek>,
        intervalDays: Int?,
        mealRelation: MealRelation,
        medForm: MedForm,
        doseLabel: String,
        snoozeMinutes: Int,
    ) = attempt {
        activityRepo.saveReminderSchedule(
            patientId = patientId,
            medicationId = medicationId,
            times = times,
            scheduleType = scheduleType,
            daysOfWeek = daysOfWeek,
            intervalDays = intervalDays,
            anchorDate = java.time.LocalDate.now(),
            mealRelation = mealRelation,
            medForm = medForm,
            doseLabel = doseLabel,
            snoozeMinutes = snoozeMinutes,
        )
    }

    suspend fun configureRefill(medicationId: String, remaining: Int?, threshold: Int?, enabled: Boolean) =
        attempt { repo.configureRefillAlert(medicationId, remaining, threshold, enabled) }

    suspend fun logRefill(medicationId: String, addedDoses: Int) =
        attempt { repo.logRefill(medicationId, addedDoses) }

    suspend fun addExternal(input: PrescriptionItemInput, source: MedicationSource, notes: String) = attempt { repo.addExternalMedication(patientId, input, source, notes) }
    suspend fun stop(id: String, reason: String, completed: Boolean) = attempt { repo.stopMedication(id, reason, completed) }
    suspend fun reconcile(stop: Map<String, String>) = attempt { repo.reconcile(patientId, stop) }
}

@HiltViewModel
class PrescriptionViewModel @Inject constructor(
    private val repo: PrescriptionRepository,
    private val patients: PatientRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val prescriptionId: String = checkNotNull(savedState.get<String>("prescriptionId"))
    val staffId = sessions.current()?.staffId
    val canPrescribe = sessions.current()?.has(Permission.PRESCRIBE) == true

    val prescription: StateFlow<LoadState<Prescription?>> = repo.observePrescription(prescriptionId).load(this, "Could not open this prescription.")
    val items: StateFlow<LoadState<List<PrescriptionItem>>> = repo.observeItems(prescriptionId).load(this, "Could not load medicines.")

    private val _patient = MutableStateFlow<Patient?>(null)
    val patient: StateFlow<Patient?> = _patient.asStateFlow()
    private val _allergies = MutableStateFlow<List<Allergy>?>(null)
    /** null = could not be loaded (shown as a warning, never as "no allergies"). */
    val allergies: StateFlow<List<Allergy>?> = _allergies.asStateFlow()

    private val _message = MutableStateFlow<FormError?>(null)
    val message: StateFlow<FormError?> = _message.asStateFlow()
    private val _info = MutableStateFlow<String?>(null)
    val info: StateFlow<String?> = _info.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                val rx = repo.observePrescription(prescriptionId).first() ?: return@runCatching
                _patient.value = patients.observePatient(rx.patientId).first()
                _allergies.value = patients.observeAllergies(rx.patientId).first()
            }
        }
    }

    fun dismiss() { _message.value = null; _info.value = null }

    suspend fun search(q: String): List<CatalogMedicine> = runCatching { repo.searchCatalog(q) }.getOrDefault(emptyList())

    /** Returns null when added; the item's warnings then show in the list for acknowledgement. */
    suspend fun addItem(input: PrescriptionItemInput): FormError? = attempt { repo.addItem(prescriptionId, input) }

    fun removeItem(id: String) = run(null) { repo.removeItem(id) }
    suspend fun acknowledge(itemId: String, reason: String) = attempt { repo.acknowledgeWarnings(itemId, reason) }
    fun saveNotes(notes: String) = run("Pharmacy notes saved") { repo.setPharmacyNotes(prescriptionId, notes) }
    fun issue() = run("Prescription issued") { repo.issue(prescriptionId) }
    suspend fun cancel(reason: String) = attempt { repo.cancel(prescriptionId, reason) }
    suspend fun printData(): PrescriptionPrintData? = runCatching { repo.printData(prescriptionId) }
        .onFailure { if (it is CancellationException) throw it; _message.value = it.toFormError() }.getOrNull()

    private fun run(success: String?, block: suspend () -> Unit) {
        viewModelScope.launch {
            val e = attempt(block)
            _message.value = e
            if (e == null && success != null) _info.value = success
        }
    }
}

@HiltViewModel
class CatalogViewModel @Inject constructor(private val repo: PrescriptionRepository) : ViewModel() {
    val catalog: StateFlow<LoadState<List<CatalogMedicine>>> =
        runCatching { repo.observeCatalog() }.getOrElse { kotlinx.coroutines.flow.flow { throw it } }.load(this, "You do not have access to the medicine catalog.")

    suspend fun add(name: String, ingredient: String, strength: String, form: String, route: String) =
        attempt { repo.addCatalogMedicine(name, ingredient, strength, form, route) }

    fun deactivate(id: String) = viewModelScope.launch { attempt { repo.deactivateCatalogMedicine(id) } }
}
