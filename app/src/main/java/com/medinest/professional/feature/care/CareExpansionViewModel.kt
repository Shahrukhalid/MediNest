package com.medinest.professional.feature.care

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.CareExpansionRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.ActivityCategory
import com.medinest.professional.core.model.ActivityIntensity
import com.medinest.professional.core.model.CarePlan
import com.medinest.professional.core.model.CarePlanCategory
import com.medinest.professional.core.model.CarePlanStatus
import com.medinest.professional.core.model.CarePlanTaskStatus
import com.medinest.professional.core.model.ConsentType
import com.medinest.professional.core.model.DietaryCategory
import com.medinest.professional.core.model.DietaryRestriction
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.FluidType
import com.medinest.professional.core.model.HydrationLog
import com.medinest.professional.core.model.MaternalHealthRecord
import com.medinest.professional.core.model.MaternalPhase
import com.medinest.professional.core.model.MealType
import com.medinest.professional.core.model.MentalWellnessLog
import com.medinest.professional.core.model.NutritionLog
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PhysicalActivityLog
import com.medinest.professional.core.model.SymptomLog
import com.medinest.professional.core.model.SymptomStatus
import com.medinest.professional.core.model.UnifiedTimelineItem
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.patients.LoadState
import com.medinest.professional.feature.pediatric.parseDate
import com.medinest.professional.feature.pediatric.parseDateTime
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CareExpansionViewModel @Inject constructor(
    private val repo: CareExpansionRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
    private val secrets: com.medinest.professional.core.data.SecretStore,
) : ViewModel() {
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))

    /** First day of the last period, for the pregnancy guide; kept encrypted on this phone. */
    private val _lmp = kotlinx.coroutines.flow.MutableStateFlow(runCatching { secrets.get("lmp_$patientId") }.getOrNull()?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() })
    val lmp: kotlinx.coroutines.flow.StateFlow<java.time.LocalDate?> = _lmp

    fun setLmp(raw: String): String? {
        val d = runCatching { java.time.LocalDate.parse(raw.trim()) }.getOrNull() ?: return "Use YYYY-MM-DD"
        if (com.medinest.professional.core.model.PregnancyGuide.status(d, java.time.LocalDate.now()) == null) return "Enter a date within the last 44 weeks"
        runCatching { secrets.put("lmp_$patientId", d.toString()) }
        _lmp.value = d
        return null
    }

    fun clearLmp() { runCatching { secrets.put("lmp_$patientId", null) }; _lmp.value = null }
    private val s = sessions.current()
    val canViewCare = s?.let { it.has(Permission.VIEW_CLINICAL_NOTES) || it.has(Permission.RECORD_VITALS) } == true
    val canWriteCare = s?.let { it.has(Permission.WRITE_CLINICAL_NOTES) || it.has(Permission.RECORD_VITALS) } == true
    val canApproveCarePlan = s?.has(Permission.FINALIZE_ENCOUNTER) == true

    private fun <T> Flow<T>.load(): StateFlow<LoadState<T>> =
        map<T, LoadState<T>> { LoadState.Ready(it) }
            .catch { emit(LoadState.Error("Could not load records.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val nutrition: StateFlow<LoadState<List<NutritionLog>>> = repo.observeNutrition(patientId).load()
    val restrictions: StateFlow<LoadState<List<DietaryRestriction>>> = repo.observeDietaryRestrictions(patientId).load()
    val hydration: StateFlow<LoadState<List<HydrationLog>>> = repo.observeHydration(patientId).load()
    val symptoms: StateFlow<LoadState<List<SymptomLog>>> = repo.observeSymptoms(patientId).load()
    val physicalActivity: StateFlow<LoadState<List<PhysicalActivityLog>>> = repo.observePhysicalActivity(patientId).load()
    val maternal: StateFlow<LoadState<List<MaternalHealthRecord>>> = repo.observeMaternalHealth(patientId).load()
    val wellness: StateFlow<LoadState<List<MentalWellnessLog>>> = repo.observeMentalWellness(patientId).load()
    val carePlans: StateFlow<LoadState<List<CarePlan>>> = repo.observeCarePlans(patientId).load()

    val maternalConsent: StateFlow<Boolean> = repo.observeConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING)
        .catch { emit(false) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val wellnessConsent: StateFlow<Boolean> = repo.observeConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING)
        .catch { emit(false) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _includeAudit = MutableStateFlow(true)
    val includeAudit: StateFlow<Boolean> = _includeAudit.asStateFlow()

    val unifiedTimeline: StateFlow<LoadState<List<UnifiedTimelineItem>>> = _includeAudit
        .flatMapLatest { repo.observeUnifiedTimeline(patientId, it) }
        .load()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun setIncludeAudit(include: Boolean) { _includeAudit.value = include }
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

    fun setConsent(type: ConsentType, granted: Boolean) = launchAct { repo.setConsent(patientId, type, granted) }

    suspend fun addNutrition(at: String, meal: MealType, foods: String, portion: String, kcal: String, notes: String, source: EntrySource) =
        attempt { repo.addNutrition(patientId, parseDateTime("time", at), meal, foods, portion, kcal, notes, source) }

    suspend fun addRestriction(restriction: String, category: DietaryCategory, notes: String, source: EntrySource) =
        attempt { repo.addDietaryRestriction(patientId, restriction, category, notes, source) }

    fun toggleRestriction(id: String, active: Boolean) = launchAct { repo.setDietaryRestrictionActive(patientId, id, active) }

    suspend fun addHydration(at: String, fluid: FluidType, amountMl: String, notes: String, source: EntrySource) =
        attempt { repo.addHydration(patientId, parseDateTime("time", at), fluid, amountMl, notes, source) }

    fun quickHydration(fluid: FluidType, amountMl: Double) =
        launchAct { repo.addHydration(patientId, java.time.Instant.now(), fluid, amountMl.toInt().toString(), "", EntrySource.CAREGIVER) }

    suspend fun addSymptom(at: String, type: String, severity: Int, durationMin: String, status: SymptomStatus, notes: String, source: EntrySource) =
        attempt { repo.addSymptom(patientId, parseDateTime("time", at), type, severity, durationMin, status, notes, source) }

    fun updateSymptomStatus(id: String, status: SymptomStatus) = launchAct { repo.updateSymptomStatus(patientId, id, status) }

    suspend fun addPhysicalActivity(at: String, category: ActivityCategory, name: String, durationMin: String, intensity: ActivityIntensity, aid: String, pain: Boolean?, notes: String, source: EntrySource) =
        attempt { repo.addPhysicalActivity(patientId, parseDateTime("time", at), category, name, durationMin, intensity, aid, pain, notes, source) }

    suspend fun addMaternal(
        date: String, phase: MaternalPhase, gw: String, gd: String, pp: String,
        fh: String, fhr: String, fm: String, bleed: String, bp: String, lact: String, inc: String, notes: String, source: EntrySource,
    ) = attempt {
        val d = parseDate("recordedDate", date) ?: LocalDate.now()
        repo.addMaternalHealth(patientId, d, phase, gw, gd, pp, fh, fhr, fm, bleed, bp, lact, inc, notes, source)
    }

    suspend fun addWellness(at: String, mood: Int, stress: Int, sleepQ: Int?, triggers: String, coping: String, journal: String, isPrivate: Boolean, source: EntrySource) =
        attempt { repo.addMentalWellness(patientId, parseDateTime("time", at), mood, stress, sleepQ, triggers, coping, journal, isPrivate, source) }

    suspend fun createCarePlan(
        title: String, category: CarePlanCategory, goals: String, instructions: String,
        startDate: String, targetEnd: String, followUp: String, initialTask: String, approveNow: Boolean,
    ) = attempt {
        val s = parseDate("startDate", startDate) ?: LocalDate.now()
        val tasks = if (initialTask.isBlank()) emptyList() else listOf(initialTask.trim() to "")
        repo.createCarePlan(patientId, title, category, goals, instructions, s, parseDate("targetEndDate", targetEnd), parseDate("followUpDate", followUp), tasks, approveNow)
    }

    fun approveCarePlan(planId: String) = launchAct { repo.approveCarePlan(planId) }
    fun setCarePlanStatus(planId: String, status: CarePlanStatus) = launchAct { repo.updateCarePlanStatus(planId, status) }
    suspend fun addCarePlanTask(planId: String, title: String, freq: String, due: String) =
        attempt { repo.addCarePlanTask(planId, title, freq, parseDate("dueDate", due)) }
    fun setTaskStatus(taskId: String, status: CarePlanTaskStatus) = launchAct { repo.setCarePlanTaskStatus(taskId, status) }

    fun markInError(kind: String, id: String) = launchAct { repo.markCareEntryInError(patientId, kind, id) }
}
