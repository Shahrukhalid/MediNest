package com.medinest.professional.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.data.ClinicalRepository
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.model.PatientFilter
import com.medinest.professional.core.model.PatientSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(val auditEntryCount: Int, val totalPatients: Int? = null, val newPatients30d: Int? = null, val pendingFollowUps: Int? = null) : DashboardUiState
    data class Error(val message: String) : DashboardUiState
}

/** Every number shown on the dashboard is computed from Room records the user may see; nothing is synthesized. */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    auditLogDao: AuditLogDao,
    patients: PatientRepository,
    clinical: ClinicalRepository,
) : ViewModel() {
    private val followUps: Flow<Int?> =
        runCatching { clinical.observePendingFollowUps(patients.today()) }.getOrElse { flowOf(null) }

    private val patientList: Flow<List<PatientSummary>?> =
        runCatching { patients.observeDirectory(PatientFilter()) }.getOrElse { flowOf(null) }

    val state: StateFlow<DashboardUiState> = combine(auditLogDao.observeCount(), patientList, followUps) { audit, list, fu ->
        val cutoff = patients.today().minusDays(30).atStartOfDay(ZoneId.systemDefault()).toInstant()
        DashboardUiState.Ready(audit, list?.size, list?.count { !it.patient.registeredAt.isBefore(cutoff) }, fu) as DashboardUiState
    }
        .catch { emit(DashboardUiState.Error("Could not read the local database.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)
}
