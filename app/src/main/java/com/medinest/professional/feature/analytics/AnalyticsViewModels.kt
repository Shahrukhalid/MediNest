package com.medinest.professional.feature.analytics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AnalyticsRepository
import com.medinest.professional.core.data.ClinicAnalytics
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.data.TrendMetric
import com.medinest.professional.core.data.TrendResult
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Granularity
import com.medinest.professional.core.model.MedicationSpan
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.RangePreset
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.feature.patients.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject

data class TrendQuery(
    val metric: TrendMetric = TrendMetric.WEIGHT,
    val labTest: String? = null,
    val preset: RangePreset = RangePreset.D90,
    val customFrom: String = "",
    val customTo: String = "",
    val granularity: Granularity = Granularity.RAW,
)

@HiltViewModel
class PatientTrendsViewModel @Inject constructor(
    private val repo: AnalyticsRepository,
    private val patients: PatientRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val _query = MutableStateFlow(TrendQuery())
    val query: StateFlow<TrendQuery> = _query.asStateFlow()
    private val _result = MutableStateFlow<LoadState<TrendResult>>(LoadState.Loading)
    val result: StateFlow<LoadState<TrendResult>> = _result.asStateFlow()
    private val _labTests = MutableStateFlow<List<String>>(emptyList())
    val labTests: StateFlow<List<String>> = _labTests.asStateFlow()
    private val _meds = MutableStateFlow<List<MedicationSpan>>(emptyList())
    val meds: StateFlow<List<MedicationSpan>> = _meds.asStateFlow()
    private val _patient = MutableStateFlow<Patient?>(null)
    val patient: StateFlow<Patient?> = _patient.asStateFlow()
    private val _zone = MutableStateFlow(ZoneId.systemDefault())
    val zone: StateFlow<ZoneId> = _zone.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { _zone.value = repo.clinicZone() }
            runCatching { _patient.value = patients.observePatient(patientId).first() }
            runCatching { _labTests.value = repo.labTests(patientId) }
            runCatching { _meds.value = repo.medicationHistory(patientId) }
            load()
        }
    }

    fun update(t: TrendQuery.() -> TrendQuery) {
        _query.update(t)
        viewModelScope.launch { load() }
    }

    /** Resolves the selected range to [from, to) instants in the clinic timezone. */
    fun range(q: TrendQuery = _query.value): Pair<Instant?, Instant?> {
        val z = _zone.value
        val tomorrow = ZonedDateTime.now(z).toLocalDate().plusDays(1).atStartOfDay(z).toInstant()
        return when (q.preset) {
            RangePreset.ALL -> null to null
            RangePreset.CUSTOM -> {
                val f = runCatching { LocalDate.parse(q.customFrom.trim()) }.getOrNull() ?: throw ValidationException("from", "Use YYYY-MM-DD")
                val t = runCatching { LocalDate.parse(q.customTo.trim()) }.getOrNull() ?: throw ValidationException("to", "Use YYYY-MM-DD")
                if (t.isBefore(f)) throw ValidationException("to", "End date is before start date")
                f.atStartOfDay(z).toInstant() to t.plusDays(1).atStartOfDay(z).toInstant()
            }
            else -> tomorrow.minusSeconds(86_400L * q.preset.days!!) to tomorrow
        }
    }

    private suspend fun load() {
        val q = _query.value
        _result.value = LoadState.Loading
        _result.value = try {
            val (from, to) = range(q)
            LoadState.Ready(repo.trend(patientId, q.metric, q.labTest, q.granularity, from, to))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadState.Error(e.toFormError().message)
        }
    }
}

@HiltViewModel
class ClinicAnalyticsViewModel @Inject constructor(private val repo: AnalyticsRepository) : ViewModel() {
    private val _state = MutableStateFlow<LoadState<ClinicAnalytics>>(LoadState.Loading)
    val state: StateFlow<LoadState<ClinicAnalytics>> = _state.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        _state.value = LoadState.Loading
        _state.value = try { LoadState.Ready(repo.clinic()) } catch (e: CancellationException) { throw e } catch (e: Exception) { LoadState.Error(e.toFormError().message) }
    }
}
