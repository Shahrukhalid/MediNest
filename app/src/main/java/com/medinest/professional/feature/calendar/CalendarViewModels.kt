package com.medinest.professional.feature.calendar

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AppointmentRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Appointment
import com.medinest.professional.core.model.AppointmentDraft
import com.medinest.professional.core.model.AppointmentStatus
import com.medinest.professional.core.model.BookingResult
import com.medinest.professional.core.model.CalendarMath
import com.medinest.professional.core.model.CalendarView
import com.medinest.professional.core.model.DoctorOption
import com.medinest.professional.core.model.PatientFilter
import com.medinest.professional.core.model.PatientSummary
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.patients.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject

data class CalendarState(val view: CalendarView = CalendarView.DAY, val anchor: LocalDate = LocalDate.now())

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val repo: AppointmentRepository,
    sessions: SessionManager,
) : ViewModel() {
    val canManage = sessions.current()?.has(Permission.MANAGE_APPOINTMENTS) == true
    private val _state = MutableStateFlow(CalendarState())
    val state: StateFlow<CalendarState> = _state.asStateFlow()
    private val _zone = MutableStateFlow(ZoneId.systemDefault())
    val zone: StateFlow<ZoneId> = _zone.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { repo.clinicZone() }.onSuccess { z -> _zone.value = z; _state.update { it.copy(anchor = ZonedDateTime.now(z).toLocalDate()) } }
        }
    }

    val appointments: StateFlow<LoadState<List<Appointment>>> = _state.flatMapLatest { st ->
        flow {
            val (from, to) = CalendarMath.range(st.view, st.anchor, _zone.value)
            emitAll(repo.observeRange(from, to))
        }
    }.map<List<Appointment>, LoadState<List<Appointment>>> { LoadState.Ready(it) }
        .catch { emit(LoadState.Error("Could not load the calendar.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    fun setView(v: CalendarView) = _state.update { it.copy(view = v) }
    fun move(forward: Boolean) = _state.update { it.copy(anchor = CalendarMath.shift(it.view, it.anchor, forward)) }
    fun today() = _state.update { it.copy(anchor = ZonedDateTime.now(_zone.value).toLocalDate()) }
    fun openDay(d: LocalDate) = _state.update { it.copy(view = CalendarView.DAY, anchor = d) }
}

data class EditorState(
    val id: String? = null,
    val draft: AppointmentDraft = AppointmentDraft(),
    val appointment: Appointment? = null,
    val patientName: String? = null,
    val doctors: List<DoctorOption> = emptyList(),
    val saving: Boolean = false,
    val error: FormError? = null,
    val conflicts: List<Appointment> = emptyList(),
    val done: Boolean = false,
)

@HiltViewModel
class AppointmentEditorViewModel @Inject constructor(
    private val repo: AppointmentRepository,
    private val patients: PatientRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val editId: String? = savedState.get<String>("appointmentId")
    private val presetPatient: String? = savedState.get<String>("patientId")?.takeIf { it.isNotBlank() }
    val canManage = sessions.current()?.has(Permission.MANAGE_APPOINTMENTS) == true

    private val presetDate: LocalDate = savedState.get<String>("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
    private val _state = MutableStateFlow(EditorState(id = editId, draft = AppointmentDraft(patientId = presetPatient, date = presetDate)))
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val _search = MutableStateFlow("")
    @OptIn(ExperimentalCoroutinesApi::class)
    val patientResults: StateFlow<List<PatientSummary>> = _search.flatMapLatest { q ->
        if (q.length < 2) flow { emit(emptyList()) } else runCatching { patients.observeDirectory(PatientFilter(query = q)) }.getOrElse { flow { emit(emptyList()) } }
    }.catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            runCatching { patients.observeAssignableDoctors().first() }.onSuccess { d -> _state.update { it.copy(doctors = d) } }
            presetPatient?.let { pid -> runCatching { patients.observePatient(pid).first() }.getOrNull()?.let { p -> _state.update { it.copy(patientName = p.fullName) } } }
            if (editId != null) {
                val a = runCatching { repo.observe(editId).first() }.getOrNull() ?: return@launch
                val local = a.start.atZone(a.zone)
                _state.update {
                    it.copy(
                        appointment = a, patientName = a.patientName,
                        draft = AppointmentDraft(
                            a.type, a.title, a.patientId, a.practitionerId, local.toLocalDate(), "%02d:%02d".format(local.hour, local.minute),
                            java.time.Duration.between(a.start, a.end).toMinutes().toInt(), a.reminderMinutes, a.notes.orEmpty(),
                        ),
                    )
                }
            }
        }
    }

    fun search(q: String) { _search.value = q }
    fun edit(t: AppointmentDraft.() -> AppointmentDraft) = _state.update { it.copy(draft = it.draft.t(), error = null) }
    fun pickPatient(p: PatientSummary) { _state.update { it.copy(draft = it.draft.copy(patientId = p.patient.id), patientName = p.patient.fullName) }; _search.value = "" }
    fun dismissConflicts() = _state.update { it.copy(conflicts = emptyList()) }

    fun save(allowOverlap: Boolean = false) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, error = null, conflicts = emptyList()) }
        viewModelScope.launch {
            try {
                when (val r = repo.save(editId, _state.value.draft, allowOverlap)) {
                    is BookingResult.Saved -> _state.update { it.copy(saving = false, done = true) }
                    is BookingResult.Conflicts -> _state.update { it.copy(saving = false, conflicts = r.overlapping) }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _state.update { it.copy(saving = false, error = e.toFormError()) }
            }
        }
    }

    fun setStatus(status: AppointmentStatus, reason: String?) {
        val id = editId ?: return
        viewModelScope.launch {
            try { repo.setStatus(id, status, reason); _state.update { it.copy(done = true) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.toFormError()) } }
        }
    }

    fun cancelSeries(seriesId: String, reason: String) {
        viewModelScope.launch {
            try { repo.cancelSeries(seriesId, reason); _state.update { it.copy(done = true) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.toFormError()) } }
        }
    }
}
