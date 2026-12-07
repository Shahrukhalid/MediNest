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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.ZoneId
import javax.inject.Inject

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(val auditEntryCount: Int, val totalPatients: Int? = null, val newPatients30d: Int? = null, val pendingFollowUps: Int? = null, val todaysAppointments: Int? = null, val aiDraftsToReview: Int? = null) : DashboardUiState
    data class Error(val message: String) : DashboardUiState
}

/** Every number shown on the dashboard is computed from Room records the user may see; nothing is synthesized. */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    auditLogDao: AuditLogDao,
    patients: PatientRepository,
    clinical: ClinicalRepository,
    appointments: com.medinest.professional.core.data.AppointmentRepository,
    ai: com.medinest.professional.core.data.AiRepository,
    activity: com.medinest.professional.core.data.ActivityRepository? = null,
) : ViewModel() {
    private val clinicFeedAll: Flow<List<com.medinest.professional.core.model.ActivityItem>> =
        (activity?.clinicFeed(24) ?: kotlinx.coroutines.flow.flowOf(emptyList())).catch { emit(emptyList()) }

    val latestActivity: kotlinx.coroutines.flow.StateFlow<List<com.medinest.professional.core.model.ActivityItem>> =
        clinicFeedAll.map { it.take(6) }
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), emptyList())

    val recentConsultations: StateFlow<List<com.medinest.professional.core.model.ActivityItem>> =
        clinicFeedAll.map { l -> l.filter { it.kind == com.medinest.professional.core.model.ActivityKind.CONSULT }.take(4) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentReports: StateFlow<List<com.medinest.professional.core.model.ActivityItem>> =
        clinicFeedAll.map { l -> l.filter { it.kind == com.medinest.professional.core.model.ActivityKind.LAB || it.kind == com.medinest.professional.core.model.ActivityKind.DOCUMENT }.take(4) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val aiDrafts: Flow<Int?> = ai.observePendingDrafts().map { it as Int? }.catch { emit(null) }

    private val today: Flow<Int?> = kotlinx.coroutines.flow.flow {
        val zone = appointments.clinicZone()
        val (from, to) = com.medinest.professional.core.model.CalendarMath.range(
            com.medinest.professional.core.model.CalendarView.DAY, java.time.ZonedDateTime.now(zone).toLocalDate(), zone,
        )
        emitAll(appointments.observeRange(from, to).map { l -> l.count { it.status == com.medinest.professional.core.model.AppointmentStatus.SCHEDULED } as Int? })
    }.catch { emit(null) }

    private val followUps: Flow<Int?> =
        runCatching { clinical.observePendingFollowUps(patients.today()) }.getOrElse { flowOf(null) }

    private val patientList: Flow<List<PatientSummary>?> =
        runCatching { patients.observeDirectory(PatientFilter()) }.getOrElse { flowOf(null) }

    /** Five most recently registered patients the user may see. */
    val recentPatients: StateFlow<List<PatientSummary>> = patientList.map { l -> l.orEmpty().sortedByDescending { it.patient.registeredAt }.take(5) }
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Registrations per month for the last six months, counted by application code. */
    val monthlyRegistrations: StateFlow<List<com.medinest.professional.core.model.CountBucket>> = patientList.map { l ->
        val today = patients.today()
        com.medinest.professional.core.model.Analytics.countBuckets(
            l.orEmpty().map { it.patient.registeredAt }, com.medinest.professional.core.model.Granularity.MONTH, ZoneId.systemDefault(),
            today.minusMonths(5).withDayOfMonth(1), today,
        )
    }.catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<DashboardUiState> = combine(auditLogDao.observeCount(), patientList, followUps, today, aiDrafts) { audit, list, fu, td, aid ->
        val cutoff = patients.today().minusDays(30).atStartOfDay(ZoneId.systemDefault()).toInstant()
        DashboardUiState.Ready(audit, list?.size, list?.count { !it.patient.registeredAt.isBefore(cutoff) }, fu, td, aid) as DashboardUiState
    }
        .catch { emit(DashboardUiState.Error("Could not read the local database.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState.Loading)
}
