package com.medinest.professional.feature.analytics

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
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
    /** From the route on a patient's trends page; chosen with [select] on the family Health tab. */
    var patientId: String = savedState.get<String>("patientId").orEmpty()
        private set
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

    init { if (patientId.isNotEmpty()) reload() }

    /** Switches to another family member and reloads everything for them. */
    fun select(id: String) {
        if (id == patientId) return
        patientId = id
        _labTests.value = emptyList(); _meds.value = emptyList(); _patient.value = null
        _query.update { it.copy(labTest = null) }
        reload()
    }

    /** Reloads the chart, e.g. after a quick log. */
    fun refresh() { if (patientId.isNotEmpty()) reload() }

    private fun reload() {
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

/** Family Health tab: everyone in the family, the chosen member's medicine adherence, and their trends. */
@HiltViewModel
class FamilyHealthViewModel @Inject constructor(
    patients: PatientRepository,
    private val activity: com.medinest.professional.core.data.ActivityRepository,
    private val clinical: com.medinest.professional.core.data.ClinicalRepository,
    private val care: com.medinest.professional.core.data.CareExpansionRepository,
    private val programs: com.medinest.professional.core.data.ClinicalProgramsRepository,
    val healthConnect: com.medinest.professional.feature.health.HealthConnectImporter,
) : ViewModel() {
    private val _hc = MutableStateFlow<String?>(null)
    /** Health Connect import progress or result, shown under the button. */
    val hcMessage: StateFlow<String?> = _hc.asStateFlow()
    private val _hcBusy = MutableStateFlow(false)
    val hcBusy: StateFlow<Boolean> = _hcBusy.asStateFlow()

    fun hcSay(msg: String?) { _hc.value = msg }

    /** Imports for the selected member; [done] receives the number added, null on failure. */
    fun importHealthConnect(done: (Int?) -> Unit) {
        val id = _selected.value ?: return
        viewModelScope.launch {
            _hcBusy.value = true
            val n = try { healthConnect.import(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            _hcBusy.value = false
            done(n)
        }
    }

    /** Quick log: blood sugar in mg/dL, fasting or after a meal, entered by the family. */
    fun logGlucose(value: String, fasting: Boolean) = save {
        val m = if (fasting) com.medinest.professional.core.model.ChronicMetricName.FASTING_GLUCOSE else com.medinest.professional.core.model.ChronicMetricName.POSTPRANDIAL_GLUCOSE
        programs.logChronicMetric(_selected.value ?: return@save, com.medinest.professional.core.model.ChronicMetricInput(m, value, unit = m.defaultUnit, provenance = com.medinest.professional.core.model.EntryProvenance.CAREGIVER))
    }

    private val _logResult = MutableStateFlow<String?>(null)
    /** Null while idle; "" after a successful save; otherwise the error to show in the quick-log sheet. */
    val logResult: StateFlow<String?> = _logResult.asStateFlow()

    fun clearLog() { _logResult.value = null }

    /** Quick log: one reading (both numbers for blood pressure) for the selected member, timed now. */
    fun logReading(type: com.medinest.professional.core.model.VitalType, value: String, value2: String) = save {
        clinical.recordVitals(_selected.value ?: return@save, listOf(com.medinest.professional.core.model.VitalInput(type, value.trim(), value2.trim())), java.time.Instant.now(), null)
    }

    /** Quick log: a symptom with severity 1–10, entered by the family. */
    fun logSymptom(name: String, severity: Int) = save {
        care.addSymptom(_selected.value ?: return@save, java.time.Instant.now(), name, severity, "", com.medinest.professional.core.model.SymptomStatus.ONGOING, "", com.medinest.professional.core.model.EntrySource.CAREGIVER)
    }

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch {
            _logResult.value = try { block(); "" } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError().message }
        }
    }

    val members: StateFlow<List<Patient>> = patients.observeDirectory(com.medinest.professional.core.model.PatientFilter())
        .map { l -> l.map { it.patient } }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val adherence: StateFlow<com.medinest.professional.core.model.AdherenceSummary?> = _selected
        .flatMapLatest { id -> if (id == null) flowOf(null) else activity.adherence(id, 30).catch { emit(com.medinest.professional.core.model.AdherenceSummary(0, 0, 0, 0, 0, null)) } }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), null)

    fun select(id: String) { _selected.value = id }
}
