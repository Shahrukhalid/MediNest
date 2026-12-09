package com.medinest.professional.feature.pediatric

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ActivityRepository
import com.medinest.professional.core.data.PediatricRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.ActiveSleepTimer
import com.medinest.professional.core.model.AlertPrefs
import com.medinest.professional.core.model.BreastSide
import com.medinest.professional.core.model.DigestionEvent
import com.medinest.professional.core.model.DigestionLog
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.FeedType
import com.medinest.professional.core.model.FeedingLog
import com.medinest.professional.core.model.GrowthInput
import com.medinest.professional.core.model.GrowthPoint
import com.medinest.professional.core.model.Milestone
import com.medinest.professional.core.model.MilestoneDomain
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.SleepKind
import com.medinest.professional.core.model.SleepLog
import com.medinest.professional.core.model.SleepQuality
import com.medinest.professional.core.model.StoolConsistency
import com.medinest.professional.core.model.Vaccination
import com.medinest.professional.core.model.VaccineStatus
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.patients.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

val DATE_TIME_INPUT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** Parses "yyyy-MM-dd HH:mm" in the device timezone; throws a field error instead of guessing. */
fun parseDateTime(field: String, raw: String): Instant = runCatching {
    LocalDateTime.parse(raw.trim(), DATE_TIME_INPUT).atZone(ZoneId.systemDefault()).toInstant()
}.getOrElse { throw ValidationException(field, "Use the format YYYY-MM-DD HH:MM") }

fun parseDate(field: String, raw: String): LocalDate? = raw.trim().ifEmpty { null }?.let {
    runCatching { LocalDate.parse(it) }.getOrElse { throw ValidationException(field, "Use the format YYYY-MM-DD") }
}

fun nowInput(): String = LocalDateTime.now().format(DATE_TIME_INPUT)

@HiltViewModel
class PediatricViewModel @Inject constructor(
    private val repo: PediatricRepository,
    private val activityRepo: ActivityRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    val canRecord = sessions.current()?.has(Permission.RECORD_VITALS) == true
    val canRecordMilestones = sessions.current()?.let { it.has(Permission.RECORD_VITALS) || it.has(Permission.WRITE_CLINICAL_NOTES) } == true
    val who get() = repo.whoTables()

    private fun <T> Flow<T>.load(): StateFlow<LoadState<T>> =
        map<T, LoadState<T>> { LoadState.Ready(it) }.catch { emit(LoadState.Error("Could not load these records.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val growth: StateFlow<LoadState<List<GrowthPoint>>> = repo.observeGrowth(patientId).load()
    val feeding: StateFlow<LoadState<List<FeedingLog>>> = repo.observeFeeding(patientId).load()
    val sleep: StateFlow<LoadState<List<SleepLog>>> = repo.observeSleep(patientId).load()
    val sleepTimer: StateFlow<ActiveSleepTimer?> = repo.observeActiveSleepTimer(patientId)
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val alertPrefs: StateFlow<AlertPrefs?> = activityRepo.prefs(patientId)
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val digestion: StateFlow<LoadState<List<DigestionLog>>> = repo.observeDigestion(patientId).load()
    val vaccinations: StateFlow<LoadState<List<Vaccination>>> = repo.observeVaccinations(patientId).load()
    val milestones: StateFlow<LoadState<List<Milestone>>> = repo.observeMilestones(patientId).load()

    private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
        block(); null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError() }

    suspend fun addGrowth(input: GrowthInput) = attempt { repo.addGrowth(patientId, input) }

    suspend fun addFeeding(
        at: String,
        type: FeedType,
        side: BreastSide?,
        duration: String,
        qty: String,
        notes: String,
        foodItem: String = "",
        quantityUnit: String = "",
        source: EntrySource = EntrySource.CAREGIVER,
    ) = attempt { repo.addFeeding(patientId, parseDateTime("time", at), type, side, duration, qty, notes, foodItem, quantityUnit, source) }

    suspend fun saveFeedingReminders(intervalMin: Int?, times: List<java.time.LocalTime>) = attempt {
        val current = alertPrefs.value ?: AlertPrefs()
        activityRepo.savePrefs(patientId, current.copy(muted = false, feedIntervalMin = intervalMin, feedingReminderTimes = times))
    }

    suspend fun addSleep(
        start: String,
        end: String,
        kind: SleepKind,
        notes: String,
        wakeCount: Int? = null,
        quality: SleepQuality? = null,
        source: EntrySource = EntrySource.CAREGIVER,
    ) = attempt { repo.addSleep(patientId, parseDateTime("start", start), parseDateTime("end", end), kind, notes, wakeCount, quality, source) }

    fun startSleepTimer(kind: SleepKind, source: EntrySource = EntrySource.CAREGIVER) = viewModelScope.launch {
        attempt { repo.startSleepTimer(patientId, kind, source) }
    }

    suspend fun stopSleepTimer(wakeCount: Int? = null, quality: SleepQuality? = null) = attempt {
        repo.stopSleepTimer(patientId, wakeCount, quality)
    }

    fun cancelSleepTimer() = viewModelScope.launch { attempt { repo.cancelSleepTimer(patientId) } }

    suspend fun addDigestion(at: String, event: DigestionEvent, consistency: StoolConsistency?, color: String, notes: String) =
        attempt { repo.addDigestion(patientId, parseDateTime("time", at), event, consistency, color, notes) }

    suspend fun addVaccination(name: String, dose: String, status: VaccineStatus, given: String, due: String, lot: String, site: String, notes: String) =
        attempt { repo.addVaccination(patientId, name, dose, status, parseDate("givenOn", given), parseDate("dueOn", due), lot, site, notes) }

    suspend fun addEpiSchedule(): FormError? = attempt { repo.addEpiSchedule(patientId) }

    suspend fun markGiven(id: String, date: String, lot: String, site: String) =
        attempt { repo.markVaccineGiven(id, parseDate("givenOn", date) ?: throw ValidationException("givenOn", "Required"), lot, site) }

    suspend fun addMilestone(domain: MilestoneDomain, description: String, achieved: String, notes: String) =
        attempt { repo.addMilestone(patientId, domain, description, parseDate("achievedOn", achieved), notes) }

    fun inError(kind: String, id: String) = viewModelScope.launch { attempt { repo.markInError(patientId, kind, id) } }
}
