package com.medinest.professional.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.database.dao.AuditLogDao
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(val auditEntryCount: Int) : DashboardUiState
    data class Error(val message: String) : DashboardUiState
}

/** Every number shown on the dashboard is read from Room; nothing is synthesized. */
@HiltViewModel
class DashboardViewModel @Inject constructor(auditLogDao: AuditLogDao) : ViewModel() {
    val state: StateFlow<DashboardUiState> = auditLogDao.observeCount()
        .map<Int, DashboardUiState> { DashboardUiState.Ready(it) }
        .catch { emit(DashboardUiState.Error("Could not read the local database.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)
}
