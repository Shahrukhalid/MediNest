package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ActivityDao
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.dao.CareExpansionDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.CarePlanEntity
import com.medinest.professional.core.database.entity.CarePlanTaskEntity
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import com.medinest.professional.core.database.entity.DietaryRestrictionEntity
import com.medinest.professional.core.database.entity.HydrationLogEntity
import com.medinest.professional.core.database.entity.MaternalHealthEntity
import com.medinest.professional.core.database.entity.MentalWellnessEntity
import com.medinest.professional.core.database.entity.NutritionLogEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PhysicalActivityLogEntity
import com.medinest.professional.core.database.entity.SymptomLogEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ActivityGroup
import com.medinest.professional.core.model.ActivityKind
import com.medinest.professional.core.model.CarePlan
import com.medinest.professional.core.model.CarePlanCategory
import com.medinest.professional.core.model.CarePlanStatus
import com.medinest.professional.core.model.CarePlanTask
import com.medinest.professional.core.model.CarePlanTaskStatus
import com.medinest.professional.core.model.ConflictException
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
import com.medinest.professional.core.model.MoodLevel
import com.medinest.professional.core.model.NutritionLog
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PhysicalActivityLog
import com.medinest.professional.core.model.ActivityCategory
import com.medinest.professional.core.model.ActivityIntensity
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.SymptomLog
import com.medinest.professional.core.model.SymptomSeverity
import com.medinest.professional.core.model.SymptomStatus
import com.medinest.professional.core.model.TimelineCategory
import com.medinest.professional.core.model.UnifiedTimelineItem
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Nutrition, hydration, symptoms, physical activity, maternal health, mental wellness, care plans,
 * privacy consents, and the unified chronological patient timeline.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class CareExpansionRepository @Inject constructor(
    private val dao: CareExpansionDao,
    private val patients: PatientDao,
    private val activityDao: ActivityDao,
    private val auditLogDao: AuditLogDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Pair<Session, PatientEntity> {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s to p
    }

    private suspend fun requireCareView(patientId: String) =
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)

    private suspend fun requireCareWrite(patientId: String) =
        requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)

    private fun checkTime(t: Instant, field: String = "time") {
        if (t.isAfter(clock.instant().plusSeconds(300))) throw ValidationException(field, "Cannot be in the future")
    }

    // ---------- Consents for sensitive tracking ----------

    fun observeConsent(patientId: String, type: ConsentType): Flow<Boolean> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(patients.observeLatestConsent(patientId, type.name).map { it == true })
    }

    suspend fun setConsent(patientId: String, type: ConsentType, granted: Boolean, notes: String = "") {
        val (s, _) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        tx.run {
            patients.insertConsent(
                ConsentRecordEntity(
                    id = UUID.randomUUID().toString(),
                    patientId = patientId,
                    consentType = type.name,
                    granted = granted,
                    notes = Validators.optionalText(notes, 300),
                    recordedAt = clock.millis(),
                    recordedBy = s.staffId,
                    providerScope = null,
                ),
            )
            audit.log(s.staffId, if (granted) "CONSENT_GRANTED_${type.name}" else "CONSENT_REVOKED_${type.name}", "patient", patientId)
        }
    }

    // ---------- Nutrition & Dietary Restrictions ----------

    fun observeNutrition(patientId: String): Flow<List<NutritionLog>> = flow {
        requireCareView(patientId)
        emitAll(dao.observeNutrition(patientId).map { l ->
            l.map {
                NutritionLog(
                    it.id, Instant.ofEpochMilli(it.loggedAt), MealType.valueOf(it.mealType),
                    it.foodItems, it.portion, it.caloriesKcal, it.notes, EntrySource.valueOf(it.recordedSource),
                )
            }
        })
    }

    suspend fun addNutrition(
        patientId: String,
        at: Instant,
        mealType: MealType,
        foodItems: String,
        portion: String,
        caloriesKcal: String,
        notes: String,
        source: EntrySource = EntrySource.CAREGIVER,
    ) {
        val (s, _) = requireCareWrite(patientId)
        checkTime(at)
        val foods = Validators.requireName("foodItems", foodItems)
        val kcal = caloriesKcal.trim().ifEmpty { null }?.let {
            val v = it.toIntOrNull() ?: throw ValidationException("caloriesKcal", "Enter a whole number")
            if (v !in 0..10_000) throw ValidationException("caloriesKcal", "Outside plausible range (0–10000 kcal)")
            v
        }
        tx.run {
            dao.insertNutrition(
                NutritionLogEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(), mealType.name,
                    foods, Validators.optionalText(portion, 80), kcal, Validators.optionalText(notes, 300),
                    source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "NUTRITION_RECORDED", "patient", patientId)
        }
    }

    fun observeDietaryRestrictions(patientId: String): Flow<List<DietaryRestriction>> = flow {
        requireCareView(patientId)
        emitAll(dao.observeDietaryRestrictions(patientId).map { l ->
            l.map {
                DietaryRestriction(
                    it.id, it.restriction, DietaryCategory.valueOf(it.category),
                    it.notes, it.isActive, EntrySource.valueOf(it.recordedSource), Instant.ofEpochMilli(it.recordedAt),
                )
            }
        })
    }

    suspend fun addDietaryRestriction(
        patientId: String,
        restriction: String,
        category: DietaryCategory,
        notes: String,
        source: EntrySource = EntrySource.CLINICIAN,
    ) {
        val (s, _) = requireCareWrite(patientId)
        val clean = Validators.requireName("restriction", restriction)
        tx.run {
            dao.insertDietaryRestriction(
                DietaryRestrictionEntity(
                    UUID.randomUUID().toString(), patientId, clean, category.name,
                    Validators.optionalText(notes, 300), true, source.name, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "DIETARY_RESTRICTION_ADDED", "patient", patientId)
        }
    }

    suspend fun setDietaryRestrictionActive(patientId: String, id: String, active: Boolean) {
        val (s, _) = requireCareWrite(patientId)
        if (dao.setDietaryRestrictionActive(id, patientId, active) != 1) throw ConflictException("Restriction not found")
        audit.log(s.staffId, if (active) "DIETARY_RESTRICTION_REACTIVATED" else "DIETARY_RESTRICTION_DEACTIVATED", "patient", patientId)
    }

    // ---------- Hydration ----------

    fun observeHydration(patientId: String): Flow<List<HydrationLog>> = flow {
        requireCareView(patientId)
        emitAll(dao.observeHydration(patientId).map { l ->
            l.map {
                HydrationLog(
                    it.id, Instant.ofEpochMilli(it.loggedAt), FluidType.valueOf(it.fluidType),
                    it.amountMl, it.notes, EntrySource.valueOf(it.recordedSource),
                )
            }
        })
    }

    suspend fun addHydration(
        patientId: String,
        at: Instant,
        fluidType: FluidType,
        amountMlRaw: String,
        notes: String,
        source: EntrySource = EntrySource.CAREGIVER,
    ) {
        val (s, _) = requireCareWrite(patientId)
        checkTime(at)
        val ml = amountMlRaw.trim().replace(',', '.').toDoubleOrNull()
            ?: throw ValidationException("amountMl", "Enter fluid volume in ml")
        if (ml <= 0.0 || ml > 5000.0) throw ValidationException("amountMl", "Volume must be 1–5000 ml")
        tx.run {
            dao.insertHydration(
                HydrationLogEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(), fluidType.name,
                    ml, Validators.optionalText(notes, 300), source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "HYDRATION_RECORDED", "patient", patientId)
        }
    }

    // ---------- Symptoms ----------

    fun observeSymptoms(patientId: String): Flow<List<SymptomLog>> = flow {
        requireCareView(patientId)
        emitAll(dao.observeSymptoms(patientId).map { l ->
            l.map {
                SymptomLog(
                    it.id, Instant.ofEpochMilli(it.occurredAt), it.symptomType,
                    it.severity, SymptomSeverity.valueOf(it.severityLabel), it.durationMin,
                    SymptomStatus.valueOf(it.status), it.notes, EntrySource.valueOf(it.recordedSource),
                )
            }
        })
    }

    suspend fun addSymptom(
        patientId: String,
        at: Instant,
        symptomType: String,
        severity: Int,
        durationMinRaw: String,
        status: SymptomStatus,
        notes: String,
        source: EntrySource = EntrySource.PATIENT_REPORTED,
    ) {
        val (s, _) = requireCareWrite(patientId)
        checkTime(at)
        val type = Validators.requireName("symptomType", symptomType)
        if (severity !in 1..10) throw ValidationException("severity", "Severity must be 1–10")
        val dur = durationMinRaw.trim().ifEmpty { null }?.let {
            val d = it.toIntOrNull() ?: throw ValidationException("durationMin", "Enter duration in minutes")
            if (d !in 1..100_800) throw ValidationException("durationMin", "Duration must be 1–100800 minutes")
            d
        }
        val sevLabel = SymptomSeverity.fromScore(severity)
        tx.run {
            dao.insertSymptom(
                SymptomLogEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(), type,
                    severity, sevLabel.name, dur, status.name, Validators.optionalText(notes, 500),
                    source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "SYMPTOM_RECORDED", "patient", patientId)
        }
    }

    suspend fun updateSymptomStatus(patientId: String, id: String, status: SymptomStatus) {
        val (s, _) = requireCareWrite(patientId)
        if (dao.updateSymptomStatus(id, patientId, status.name) != 1) throw ConflictException("Symptom log not found")
        audit.log(s.staffId, "SYMPTOM_STATUS_UPDATED", "patient", patientId)
    }

    // ---------- Physical Activity ----------

    fun observePhysicalActivity(patientId: String): Flow<List<PhysicalActivityLog>> = flow {
        requireCareView(patientId)
        emitAll(dao.observePhysicalActivity(patientId).map { l ->
            l.map {
                PhysicalActivityLog(
                    it.id, Instant.ofEpochMilli(it.loggedAt), ActivityCategory.valueOf(it.category),
                    it.activityName, it.durationMin, ActivityIntensity.valueOf(it.intensity),
                    it.mobilityAid, it.painDuring, it.notes, EntrySource.valueOf(it.recordedSource),
                )
            }
        })
    }

    suspend fun addPhysicalActivity(
        patientId: String,
        at: Instant,
        category: ActivityCategory,
        activityName: String,
        durationMinRaw: String,
        intensity: ActivityIntensity,
        mobilityAid: String,
        painDuring: Boolean?,
        notes: String,
        source: EntrySource = EntrySource.CAREGIVER,
    ) {
        val (s, _) = requireCareWrite(patientId)
        checkTime(at)
        val name = Validators.requireName("activityName", activityName)
        val dur = durationMinRaw.trim().toIntOrNull() ?: throw ValidationException("durationMin", "Enter duration in minutes")
        if (dur !in 1..720) throw ValidationException("durationMin", "Duration must be 1–720 minutes")
        tx.run {
            dao.insertPhysicalActivity(
                PhysicalActivityLogEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(), category.name,
                    name, dur, intensity.name, Validators.optionalText(mobilityAid, 80), painDuring,
                    Validators.optionalText(notes, 300), source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "PHYSICAL_ACTIVITY_RECORDED", "patient", patientId)
        }
    }

    // ---------- Maternal Health (Consent + Permission Protected) ----------

    suspend fun hasMaternalRecords(patientId: String): Boolean {
        requireCareView(patientId)
        if (patients.latestConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING.name) != true) return false
        return dao.countMaternal(patientId) > 0
    }

    fun observeDataProcessingConsent(patientId: String): Flow<Boolean?> = flow {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(patients.observeLatestConsent(patientId, ConsentType.DATA_PROCESSING.name))
    }

    fun observeMaternalHealth(patientId: String): Flow<List<MaternalHealthRecord>> = flow {
        requireCareView(patientId)
        emitAll(patients.observeLatestConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING.name).flatMapLatest { consented ->
            if (consented != true) flowOf(emptyList())
            else dao.observeMaternal(patientId).map { l ->
                l.map {
                    MaternalHealthRecord(
                        it.id, LocalDate.ofEpochDay(it.recordedDateEpochDay), MaternalPhase.valueOf(it.phase),
                        it.gestationalWeeks, it.gestationalDays, it.postpartumDays,
                        it.fundalHeightCm, it.fetalHeartRateBpm, it.fetalMovements,
                        it.bleedingLevel, it.bloodPressureNote, it.lactationStatus, it.incisionStatus,
                        it.notes, EntrySource.valueOf(it.recordedSource),
                    )
                }
            }
        })
    }

    suspend fun addMaternalHealth(
        patientId: String,
        date: LocalDate,
        phase: MaternalPhase,
        gestationalWeeks: String,
        gestationalDays: String,
        postpartumDays: String,
        fundalHeightCm: String,
        fetalHeartRateBpm: String,
        fetalMovements: String,
        bleedingLevel: String,
        bpNote: String,
        lactationStatus: String,
        incisionStatus: String,
        notes: String,
        source: EntrySource = EntrySource.CLINICIAN,
    ) {
        val (s, _) = requireCareWrite(patientId)
        if (patients.latestConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING.name) != true) {
            throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        }
        if (date.isAfter(LocalDate.now(clock))) throw ValidationException("recordedDate", "Cannot be in the future")
        fun intOpt(raw: String, field: String, range: IntRange) = raw.trim().ifEmpty { null }?.let {
            val v = it.toIntOrNull() ?: throw ValidationException(field, "Enter a whole number")
            if (v !in range) throw ValidationException(field, "Outside plausible range")
            v
        }
        val gw = intOpt(gestationalWeeks, "gestationalWeeks", 1..45)
        val gd = intOpt(gestationalDays, "gestationalDays", 0..6)
        val pp = intOpt(postpartumDays, "postpartumDays", 0..365)
        val fh = fundalHeightCm.trim().ifEmpty { null }?.let {
            val v = it.replace(',', '.').toDoubleOrNull() ?: throw ValidationException("fundalHeightCm", "Enter a number")
            if (v !in 5.0..60.0) throw ValidationException("fundalHeightCm", "Outside plausible range (5–60 cm)")
            v
        }
        val fhr = intOpt(fetalHeartRateBpm, "fetalHeartRateBpm", 60..240)
        tx.run {
            dao.insertMaternal(
                MaternalHealthEntity(
                    UUID.randomUUID().toString(), patientId, date.toEpochDay(), phase.name,
                    gw, gd, pp, fh, fhr,
                    Validators.optionalText(fetalMovements, 60),
                    Validators.optionalText(bleedingLevel, 60),
                    Validators.optionalText(bpNote, 80),
                    Validators.optionalText(lactationStatus, 80),
                    Validators.optionalText(incisionStatus, 80),
                    Validators.optionalText(notes, 500),
                    source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "MATERNAL_RECORD_ADDED", "patient", patientId)
        }
    }

    // ---------- Mental Wellness (Strict Consent + Privacy Controls) ----------

    fun observeMentalWellness(patientId: String): Flow<List<MentalWellnessLog>> = flow {
        val (s, _) = requireCareView(patientId)
        // Private entries keep their free text (triggers, coping, journal) for clinicians only;
        // staff who can only record vitals see the scores.
        val canReadPrivate = s.has(Permission.VIEW_CLINICAL_NOTES)
        emitAll(patients.observeLatestConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING.name).flatMapLatest { consented ->
            if (consented != true) flowOf(emptyList())
            else dao.observeMentalWellness(patientId).map { l ->
                l.map {
                    val hide = it.isPrivate && !canReadPrivate
                    MentalWellnessLog(
                        it.id, Instant.ofEpochMilli(it.loggedAt), it.moodScore,
                        MoodLevel.fromScore(it.moodScore), it.stressLevel, it.sleepQualityRating,
                        if (hide) null else it.triggers, if (hide) null else it.copingNotes, if (hide) null else it.journalNote, it.isPrivate,
                        EntrySource.valueOf(it.recordedSource),
                    )
                }
            }
        })
    }

    suspend fun addMentalWellness(
        patientId: String,
        at: Instant,
        moodScore: Int,
        stressLevel: Int,
        sleepQualityRating: Int?,
        triggers: String,
        copingNotes: String,
        journalNote: String,
        isPrivate: Boolean = true,
        source: EntrySource = EntrySource.PATIENT_REPORTED,
    ) {
        val (s, _) = requireCareWrite(patientId)
        if (patients.latestConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING.name) != true) {
            throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        }
        checkTime(at)
        if (moodScore !in 1..5) throw ValidationException("moodScore", "Mood must be 1–5")
        if (stressLevel !in 1..5) throw ValidationException("stressLevel", "Stress must be 1–5")
        if (sleepQualityRating != null && sleepQualityRating !in 1..5) {
            throw ValidationException("sleepQualityRating", "Sleep quality must be 1–5")
        }
        val mood = MoodLevel.fromScore(moodScore)
        tx.run {
            dao.insertMentalWellness(
                MentalWellnessEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(),
                    moodScore, mood.name, stressLevel, sleepQualityRating,
                    Validators.optionalText(triggers, 200),
                    Validators.optionalText(copingNotes, 300),
                    Validators.optionalText(journalNote, 2000),
                    isPrivate, source.name, false, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "WELLNESS_LOG_ADDED", "patient", patientId)
        }
    }

    // ---------- Entered-in-error for new logs ----------

    suspend fun markCareEntryInError(patientId: String, kind: String, id: String) {
        val (s, _) = requireCareWrite(patientId)
        val n = when (kind) {
            "nutrition" -> dao.nutritionInError(id, patientId)
            "hydration" -> dao.hydrationInError(id, patientId)
            "symptom" -> dao.symptomInError(id, patientId)
            "physical_activity" -> dao.physicalActivityInError(id, patientId)
            "maternal" -> dao.maternalInError(id, patientId)
            "mental_wellness" -> dao.mentalWellnessInError(id, patientId)
            else -> 0
        }
        if (n != 1) throw ConflictException("Entry not found")
        audit.log(s.staffId, "CARE_ENTRY_IN_ERROR", "patient", patientId)
    }

    // ---------- Care Plans (Clinician Approval Required) ----------

    fun observeCarePlans(patientId: String): Flow<List<CarePlan>> = flow {
        requireCareView(patientId)
        emitAll(combine(dao.observeCarePlans(patientId), dao.observeCarePlanTasks(patientId)) { plans, tasks ->
            val byPlan = tasks.groupBy { it.carePlanId }
            plans.map { row ->
                val p = row.plan
                val planTasks = byPlan[p.id].orEmpty().map { t ->
                    CarePlanTask(
                        t.id, t.carePlanId, t.title, t.frequency, t.dueDateEpochDay?.let(LocalDate::ofEpochDay),
                        CarePlanTaskStatus.valueOf(t.status), t.completedAt?.let(Instant::ofEpochMilli), t.completedBy, t.notes,
                    )
                }
                CarePlan(
                    id = p.id, patientId = p.patientId, title = p.title,
                    category = CarePlanCategory.valueOf(p.category), goals = p.goals, instructions = p.instructions,
                    status = CarePlanStatus.valueOf(p.status), authoredBy = p.authoredBy, authorName = row.authorName,
                    approvedBy = p.approvedBy, approverName = row.approverName,
                    approvedAt = p.approvedAt?.let(Instant::ofEpochMilli),
                    startDate = LocalDate.ofEpochDay(p.startDateEpochDay),
                    targetEndDate = p.targetEndDateEpochDay?.let(LocalDate::ofEpochDay),
                    followUpDate = p.followUpDateEpochDay?.let(LocalDate::ofEpochDay),
                    reviewNotes = p.reviewNotes, tasks = planTasks,
                )
            }
        })
    }

    /** Creates a care plan. Starts as DRAFT unless authored AND explicitly approved by a doctor with FINALIZE_ENCOUNTER. */
    suspend fun createCarePlan(
        patientId: String,
        title: String,
        category: CarePlanCategory,
        goals: String,
        instructions: String,
        startDate: LocalDate,
        targetEndDate: LocalDate?,
        followUpDate: LocalDate?,
        initialTasks: List<Pair<String, String>> = emptyList(),
        approveImmediately: Boolean = false,
    ): String {
        val (s, _) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val cleanTitle = Validators.requireName("title", title)
        val cleanGoals = Validators.requireName("goals", goals)
        if (targetEndDate != null && targetEndDate.isBefore(startDate)) {
            throw ValidationException("targetEndDate", "Target end date cannot be before start date")
        }
        val canApprove = s.has(Permission.FINALIZE_ENCOUNTER)
        if (approveImmediately && !canApprove) {
            throw AccessDeniedException(Permission.FINALIZE_ENCOUNTER)
        }
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        val approved = approveImmediately && canApprove
        tx.run {
            dao.insertCarePlan(
                CarePlanEntity(
                    id = id, patientId = patientId, title = cleanTitle, category = category.name,
                    goals = cleanGoals, instructions = Validators.optionalText(instructions, 1000),
                    status = if (approved) CarePlanStatus.APPROVED.name else CarePlanStatus.DRAFT.name,
                    authoredBy = s.staffId, approvedBy = if (approved) s.staffId else null,
                    approvedAt = if (approved) now else null,
                    startDateEpochDay = startDate.toEpochDay(),
                    targetEndDateEpochDay = targetEndDate?.toEpochDay(),
                    followUpDateEpochDay = followUpDate?.toEpochDay(),
                    reviewNotes = null, createdAt = now, updatedAt = now,
                ),
            )
            initialTasks.forEachIndexed { idx, (taskTitle, freq) ->
                val tClean = taskTitle.trim()
                if (tClean.isNotEmpty()) {
                    dao.insertCarePlanTask(
                        CarePlanTaskEntity(
                            id = UUID.randomUUID().toString(), carePlanId = id, patientId = patientId,
                            title = tClean.take(160), frequency = Validators.optionalText(freq, 60),
                            dueDateEpochDay = null, status = CarePlanTaskStatus.PENDING.name,
                            completedAt = null, completedBy = null, notes = null, position = idx + 1,
                        ),
                    )
                }
            }
            audit.log(s.staffId, if (approved) "CARE_PLAN_APPROVED" else "CARE_PLAN_CREATED", "patient", patientId)
        }
        return id
    }

    /** Clinician approval gate: only doctors (FINALIZE_ENCOUNTER) can approve a clinical care plan. */
    suspend fun approveCarePlan(planId: String, reviewNotes: String = "") {
        val plan = dao.getCarePlan(planId) ?: throw ConflictException("Care plan not found")
        val (s, _) = requirePatient(plan.patientId, Permission.FINALIZE_ENCOUNTER)
        if (plan.status != CarePlanStatus.DRAFT.name) throw ConflictException("Only draft care plans can be approved")
        val now = clock.millis()
        tx.run {
            dao.updateCarePlan(
                plan.copy(
                    status = CarePlanStatus.APPROVED.name,
                    approvedBy = s.staffId,
                    approvedAt = now,
                    reviewNotes = Validators.optionalText(reviewNotes, 400),
                    updatedAt = now,
                ),
            )
            audit.log(s.staffId, "CARE_PLAN_APPROVED", "patient", plan.patientId)
        }
    }

    suspend fun updateCarePlanStatus(planId: String, status: CarePlanStatus, reviewNotes: String = "") {
        val plan = dao.getCarePlan(planId) ?: throw ConflictException("Care plan not found")
        val (s, _) = requirePatient(plan.patientId, Permission.FINALIZE_ENCOUNTER)
        if (status == CarePlanStatus.APPROVED) {
            approveCarePlan(planId, reviewNotes)
            return
        }
        val now = clock.millis()
        tx.run {
            dao.updateCarePlan(
                plan.copy(
                    status = status.name,
                    reviewNotes = Validators.optionalText(reviewNotes, 400) ?: plan.reviewNotes,
                    updatedAt = now,
                ),
            )
            audit.log(s.staffId, "CARE_PLAN_${status.name}", "patient", plan.patientId)
        }
    }

    suspend fun addCarePlanTask(planId: String, title: String, frequency: String, dueDate: LocalDate?) {
        val plan = dao.getCarePlan(planId) ?: throw ConflictException("Care plan not found")
        val (s, _) = requirePatient(plan.patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        if (plan.status == CarePlanStatus.DISCONTINUED.name || plan.status == CarePlanStatus.COMPLETED.name) {
            throw ConflictException("Cannot add tasks to a closed care plan")
        }
        val clean = Validators.requireName("taskTitle", title)
        tx.run {
            dao.insertCarePlanTask(
                CarePlanTaskEntity(
                    id = UUID.randomUUID().toString(),
                    carePlanId = planId,
                    patientId = plan.patientId,
                    title = clean,
                    frequency = Validators.optionalText(frequency, 60),
                    dueDateEpochDay = dueDate?.toEpochDay(),
                    status = CarePlanTaskStatus.PENDING.name,
                    completedAt = null,
                    completedBy = null,
                    notes = null,
                    position = dao.maxTaskPosition(planId) + 1,
                ),
            )
            audit.log(s.staffId, "CARE_PLAN_TASK_ADDED", "patient", plan.patientId)
        }
    }

    suspend fun setCarePlanTaskStatus(taskId: String, status: CarePlanTaskStatus, notes: String = "") {
        val task = dao.getCarePlanTask(taskId) ?: throw ConflictException("Task not found")
        val plan = dao.getCarePlan(task.carePlanId) ?: throw ConflictException("Care plan not found")
        val (s, _) = requireCareWrite(plan.patientId)
        if (plan.status != CarePlanStatus.APPROVED.name) {
            throw ConflictException("Care plan must be approved by a clinician before tracking tasks")
        }
        val now = clock.millis()
        tx.run {
            dao.updateCarePlanTask(
                task.copy(
                    status = status.name,
                    completedAt = if (status == CarePlanTaskStatus.COMPLETED) now else null,
                    completedBy = if (status == CarePlanTaskStatus.COMPLETED) s.staffId else null,
                    notes = Validators.optionalText(notes, 300) ?: task.notes,
                ),
            )
            audit.log(s.staffId, "CARE_PLAN_TASK_${status.name}", "patient", plan.patientId)
        }
    }

    // ---------- Unified Chronological Patient Timeline ----------

    fun observeUnifiedTimeline(patientId: String, includeAudit: Boolean = true): Flow<List<UnifiedTimelineItem>> = flow {
        val s = sessions.current() ?: throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val canCare = s.has(Permission.VIEW_CLINICAL_NOTES) || s.has(Permission.RECORD_VITALS)

        val feedFlow = if (canCare) activityDao.observeFeed(listOf(patientId), 200) else flowOf(emptyList())
        val auditFlow = if (includeAudit && s.has(Permission.VIEW_AUDIT_LOG)) auditLogDao.observeForEntity("patient", patientId) else flowOf(emptyList())
        val maternalConsentFlow = if (canCare) patients.observeLatestConsent(patientId, ConsentType.MATERNAL_HEALTH_TRACKING.name) else flowOf(null)
        val wellnessConsentFlow = if (canCare) patients.observeLatestConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING.name) else flowOf(null)
        val maternalFlow = if (canCare) dao.observeMaternal(patientId) else flowOf(emptyList())
        val wellnessFlow = if (canCare) dao.observeMentalWellness(patientId) else flowOf(emptyList())

        emitAll(
            combine(
                combine(feedFlow, auditFlow) { f, a -> f to a },
                combine(maternalConsentFlow, maternalFlow) { mc, m -> (mc == true) to m },
                combine(wellnessConsentFlow, wellnessFlow) { wc, w -> (wc == true) to w },
            ) { (feedRows, auditRows), (matOk, matRows), (wellOk, wellRows) ->
                val out = mutableListOf<UnifiedTimelineItem>()
                feedRows.forEach { r ->
                    val k = ActivityKind.entries.firstOrNull { it.name == r.kind } ?: return@forEach
                    val allowed = when (k) {
                        ActivityKind.LAB, ActivityKind.DOCUMENT -> s.has(Permission.VIEW_DOCUMENTS)
                        ActivityKind.CONSULT, ActivityKind.AI, ActivityKind.CARE_PLAN -> s.has(Permission.VIEW_CLINICAL_NOTES)
                        ActivityKind.MATERNAL, ActivityKind.WELLNESS -> false
                        else -> canCare
                    }
                    if (!allowed) return@forEach
                    val cat = when (k.group) {
                        ActivityGroup.VISITS, ActivityGroup.REPORTS -> if (k == ActivityKind.CONSULT || k == ActivityKind.CARE_PLAN) TimelineCategory.CLINICAL else TimelineCategory.RECORDS
                        ActivityGroup.MEDICINES -> TimelineCategory.MEDICINES
                        ActivityGroup.AI -> TimelineCategory.CLINICAL
                        ActivityGroup.CARE -> if (k == ActivityKind.VITAL || k == ActivityKind.SYMPTOM) TimelineCategory.CLINICAL else TimelineCategory.CARE
                    }
                    out += UnifiedTimelineItem(
                        id = "feed-${r.kind}-${r.refId}",
                        category = cat,
                        kindLabel = k.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
                        title = r.title.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
                        detail = r.detail?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
                        sourceLabel = null,
                        at = Instant.ofEpochMilli(r.at),
                    )
                }
                if (matOk) {
                    matRows.forEach { m ->
                        out += UnifiedTimelineItem(
                            id = "mat-${m.id}",
                            category = TimelineCategory.CARE,
                            kindLabel = "Maternal health",
                            title = m.phase.lowercase().replaceFirstChar { it.uppercase() } + " check-in",
                            detail = listOfNotNull(
                                m.gestationalWeeks?.let { "${it}w" },
                                m.postpartumDays?.let { "Day $it postpartum" },
                            ).joinToString(" · ").ifEmpty { null },
                            sourceLabel = EntrySource.valueOf(m.recordedSource).label,
                            at = Instant.ofEpochMilli(m.recordedAt),
                        )
                    }
                }
                if (wellOk) {
                    wellRows.forEach { w ->
                        // Privacy protection: never expose private journal notes/triggers on the shared timeline.
                        out += UnifiedTimelineItem(
                            id = "well-${w.id}",
                            category = TimelineCategory.CARE,
                            kindLabel = "Mental wellness",
                            title = "Mood & stress check-in",
                            detail = if (w.isPrivate) "Private entry (open Wellness section to view)" else "Mood ${w.moodScore}/5 · Stress ${w.stressLevel}/5",
                            sourceLabel = EntrySource.valueOf(w.recordedSource).label,
                            at = Instant.ofEpochMilli(w.loggedAt),
                        )
                    }
                }
                auditRows.forEach { a ->
                    out += UnifiedTimelineItem(
                        id = "audit-${a.id}",
                        category = TimelineCategory.AUDIT,
                        kindLabel = "Audit",
                        title = a.action.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
                        detail = null,
                        sourceLabel = null,
                        at = Instant.ofEpochMilli(a.occurredAtEpochMs),
                    )
                }
                out.sortedByDescending { it.at }
            },
        )
    }
}
