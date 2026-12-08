package com.medinest.professional.feature.patients

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.PatientProfileRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.DirectiveInput
import com.medinest.professional.core.model.EmergencyInfo
import com.medinest.professional.core.model.IdentifiersInput
import com.medinest.professional.core.model.PatientTag
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.SocialHistory
import com.medinest.professional.core.model.SocialHistoryInput
import com.medinest.professional.core.model.SurgicalHistoryItem
import com.medinest.professional.core.model.SurgicalInput
import com.medinest.professional.core.model.TagInput
import com.medinest.professional.core.security.SessionManager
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

@HiltViewModel
class PatientProfileExtrasViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: PatientProfileRepository,
    sessions: SessionManager,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canEditDemo = s?.has(Permission.EDIT_PATIENT_DEMOGRAPHICS) == true
    val canWriteClinical = s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canRecordVitals = s?.has(Permission.RECORD_VITALS) == true
    val canViewClinical = s?.has(Permission.VIEW_CLINICAL_NOTES) == true || canRecordVitals
    val canTag = canEditDemo || canWriteClinical || canRecordVitals
    val canFlag = canWriteClinical || canRecordVitals

    private fun <T> Flow<T>.load(): StateFlow<LoadState<T>> =
        map<T, LoadState<T>> { LoadState.Ready(it) }
            .catch { emit(LoadState.Error("Could not load records.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val emergency: StateFlow<LoadState<EmergencyInfo?>> = repo.observeEmergency(patientId).load()
    val tags: StateFlow<LoadState<List<PatientTag>>> = repo.observeTags(patientId).load()
    val surgical: StateFlow<LoadState<List<SurgicalHistoryItem>>> =
        if (canViewClinical) repo.observeSurgical(patientId).load() else MutableStateFlow<LoadState<List<SurgicalHistoryItem>>>(LoadState.Ready(emptyList()))
    val social: StateFlow<LoadState<SocialHistory?>> =
        if (canViewClinical) repo.observeSocial(patientId).load() else MutableStateFlow<LoadState<SocialHistory?>>(LoadState.Ready(null))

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
        e.toFormError().also { _error.value = it.message }
    }

    suspend fun saveIdentifiers(input: IdentifiersInput) = attempt { repo.saveIdentifiers(patientId, input) }
    suspend fun saveDirectives(input: DirectiveInput) = attempt { repo.saveDirectives(patientId, input) }
    suspend fun addTag(input: TagInput) = attempt { repo.addTag(patientId, input) }
    fun removeTag(id: String) = viewModelScope.launch { attempt { repo.removeTag(id) } }
    suspend fun addSurgical(input: SurgicalInput) = attempt { repo.addSurgical(patientId, input) }
    fun markSurgicalError(id: String) = viewModelScope.launch { attempt { repo.markSurgicalEnteredInError(id) } }
    suspend fun saveSocial(input: SocialHistoryInput) = attempt { repo.saveSocial(patientId, input) }
}
