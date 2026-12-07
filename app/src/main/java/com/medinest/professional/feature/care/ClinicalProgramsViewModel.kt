package com.medinest.professional.feature.care

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ClinicalProgramsRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.CaregiverLinkInput
import com.medinest.professional.core.model.ChronicCareTarget
import com.medinest.professional.core.model.ChronicMetricInput
import com.medinest.professional.core.model.ChronicMetricLog
import com.medinest.professional.core.model.ChronicTargetInput
import com.medinest.professional.core.model.ClinicVisit
import com.medinest.professional.core.model.ClinicVisitStage
import com.medinest.professional.core.model.FamilyCaregiverLink
import com.medinest.professional.core.model.PatientSummary
import com.medinest.professional.core.model.PendingLabInboxItem
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PreventiveInput
import com.medinest.professional.core.model.PreventiveItem
import com.medinest.professional.core.model.ReferralInput
import com.medinest.professional.core.model.ReferralStatus
import com.medinest.professional.core.model.RehabExerciseInput
import com.medinest.professional.core.model.RehabPlan
import com.medinest.professional.core.model.RehabPlanInput
import com.medinest.professional.core.model.RehabSession
import com.medinest.professional.core.model.RehabSessionInput
import com.medinest.professional.core.model.SpecialistReferral
import com.medinest.professional.core.model.TriageAcuity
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Patient-scoped ViewModel covering Chronic Care, Preventive Care, Family/Caregivers, Referrals, and Rehabilitation. */
@HiltViewModel
class ClinicalProgramsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ClinicalProgramsRepository,
    sessions: SessionManager,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canViewClinical = s?.has(Permission.VIEW_CLINICAL_NOTES) == true
    val canWriteClinical = s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canRecordVitals = s?.has(Permission.RECORD_VITALS) == true
    val canEditDemo = s?.has(Permission.EDIT_PATIENT_DEMOGRAPHICS) == true

    private fun <T> Flow<T>.load(): StateFlow<LoadState<T>> =
        map<T, LoadState<T>> { LoadState.Ready(it) }
            .catch { emit(LoadState.Error("Could not load records.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val targets: StateFlow<LoadState<List<ChronicCareTarget>>> = repo.observeTargets(patientId).load()
    val metrics: StateFlow<LoadState<List<ChronicMetricLog>>> = repo.observeChronicMetrics(patientId).load()
    val preventive: StateFlow<LoadState<List<PreventiveItem>>> = repo.observePreventive(patientId).load()
    val caregivers: StateFlow<LoadState<List<FamilyCaregiverLink>>> = repo.observeCaregivers(patientId).load()
    val referrals: StateFlow<LoadState<List<SpecialistReferral>>> = repo.observeReferrals(patientId).load()
    val rehabPlans: StateFlow<LoadState<List<RehabPlan>>> = repo.observeRehabPlans(patientId).load()
    val rehabSessions: StateFlow<LoadState<List<RehabSession>>> = repo.observeRehabSessions(patientId).load()
    val visits: StateFlow<LoadState<List<ClinicVisit>>> = repo.observeVisitsForPatient(patientId).load()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    fun dismissError() { _error.value = null }

    private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
        _error.value = null
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val fe = e.toFormError()
        _error.value = fe.message
        fe
    }

    private fun launchAct(block: suspend () -> Unit) = viewModelScope.launch { attempt(block) }

    suspend fun addTarget(input: ChronicTargetInput) = attempt { repo.addChronicTarget(patientId, input) }
    fun approveTarget(id: String) = launchAct { repo.approveChronicTarget(id) }
    suspend fun logMetric(input: ChronicMetricInput) = attempt { repo.logChronicMetric(patientId, input) }

    suspend fun addPreventive(input: PreventiveInput) = attempt { repo.addPreventiveItem(patientId, input) }
    fun completePreventive(id: String) = launchAct { repo.completePreventiveItem(id) }

    suspend fun addCaregiver(input: CaregiverLinkInput) = attempt { repo.addCaregiverLink(patientId, input) }
    fun revokeCaregiver(id: String) = launchAct { repo.revokeCaregiverLink(id) }

    suspend fun createReferral(input: ReferralInput) = attempt { repo.createReferral(patientId, input) }
    fun updateReferral(id: String, status: ReferralStatus, outcome: String) =
        launchAct { repo.updateReferralStatus(id, status, outcome) }

    suspend fun createRehabPlan(input: RehabPlanInput) = attempt { repo.createRehabPlan(patientId, input) }
    fun approveRehabPlan(id: String) = launchAct { repo.approveRehabPlan(id) }
    suspend fun addRehabExercise(planId: String, input: RehabExerciseInput, order: Int) =
        attempt { repo.addRehabExercise(planId, input, order) }
    suspend fun logRehabSession(input: RehabSessionInput) = attempt { repo.logRehabSession(patientId, input) }
}

/** Clinic-wide operational queue ViewModel: check-in, triage acuity, consultation staging, pending labs, and discharge. */
@HiltViewModel
class ClinicWorkflowViewModel @Inject constructor(
    private val repo: ClinicalProgramsRepository,
    patientsRepo: PatientRepository,
    sessions: SessionManager,
) : ViewModel() {
    private val s = sessions.current()
    val canCheckIn = s?.has(Permission.MANAGE_APPOINTMENTS) == true || s?.has(Permission.RECORD_VITALS) == true
    val canTriage = s?.has(Permission.RECORD_VITALS) == true
    val canDischarge = s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canViewLabs = s?.has(Permission.VIEW_CLINICAL_NOTES) == true

    val activeQueue: StateFlow<LoadState<List<ClinicVisit>>> = repo.observeActiveQueue()
        .map<List<ClinicVisit>, LoadState<List<ClinicVisit>>> { LoadState.Ready(it) }
        .catch { emit(LoadState.Error("Could not load clinic queue.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val pendingLabs: StateFlow<List<PendingLabInboxItem>> =
        if (canViewLabs) repo.observePendingLabReviews().catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        else MutableStateFlow(emptyList())

    val patients: StateFlow<List<PatientSummary>> = patientsRepo.observeDirectory(com.medinest.professional.core.model.PatientFilter())
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    fun dismissError() { _error.value = null }

    private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
        _error.value = null
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val fe = e.toFormError()
        _error.value = fe.message
        fe
    }

    private fun launchAct(block: suspend () -> Unit) = viewModelScope.launch { attempt(block) }

    suspend fun checkIn(patientId: String, acuity: TriageAcuity, complaint: String, notes: String) =
        attempt { repo.checkInPatient(patientId, acuity, complaint, notes) }

    fun advanceStage(visitId: String, stage: ClinicVisitStage, acuity: TriageAcuity? = null, notes: String? = null) =
        launchAct { repo.advanceVisitStage(visitId, stage, acuity, notes) }

    suspend fun discharge(visitId: String, summary: String, followUp: String) =
        attempt { repo.dischargeVisit(visitId, summary, followUp) }
}
