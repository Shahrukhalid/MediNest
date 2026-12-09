package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.CareExpansionDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PediatricDao
import com.medinest.professional.core.database.entity.ActiveSleepTimerEntity
import com.medinest.professional.core.database.entity.DigestionLogEntity
import com.medinest.professional.core.database.entity.FeedingLogEntity
import com.medinest.professional.core.database.entity.GrowthMeasurementEntity
import com.medinest.professional.core.database.entity.MilestoneEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.SleepLogEntity
import com.medinest.professional.core.database.entity.VaccinationEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ActiveSleepTimer
import com.medinest.professional.core.model.BreastSide
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DigestionEvent
import com.medinest.professional.core.model.DigestionLog
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.FeedType
import com.medinest.professional.core.model.FeedingLog
import com.medinest.professional.core.model.GrowthIndicator
import com.medinest.professional.core.model.GrowthInput
import com.medinest.professional.core.model.GrowthPoint
import com.medinest.professional.core.model.LengthMethod
import com.medinest.professional.core.model.Milestone
import com.medinest.professional.core.model.MilestoneDomain
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.SleepKind
import com.medinest.professional.core.model.SleepLog
import com.medinest.professional.core.model.SleepQuality
import com.medinest.professional.core.model.StoolConsistency
import com.medinest.professional.core.model.Vaccination
import com.medinest.professional.core.model.VaccineStatus
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pediatric records. Doctors, nurses and medical assistants record; anyone with clinical access views.
 * Mistaken entries are marked entered-in-error, never deleted. Growth assessments use the bundled WHO tables only.
 */
@Singleton
class PediatricRepository @Inject constructor(
    private val dao: PediatricDao,
    private val patients: PatientDao,
    private val who: WhoGrowth,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
    private val careDao: CareExpansionDao? = null,
) {
    /** Starts the background check that sends vaccine reminders. Set by Hilt; null in hand-built tests. */
    @set:javax.inject.Inject var activity: ActivityRepository? = null

    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Pair<Session, PatientEntity> {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s to p
    }

    private suspend fun requireView(id: String) = requirePatient(id, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
    private suspend fun requireRecord(id: String) = requirePatient(id, Permission.RECORD_VITALS)

    private fun checkTime(t: Instant, field: String = "time") {
        if (t.isAfter(clock.instant().plusSeconds(300))) throw ValidationException(field, "Cannot be in the future")
    }

    private fun num(raw: String, field: String, range: ClosedFloatingPointRange<Double>): Double? {
        val v = raw.trim().ifEmpty { return null }.replace(',', '.').toDoubleOrNull() ?: throw ValidationException(field, "Enter a number")
        if (v !in range) throw ValidationException(field, "Outside the plausible range; check for a typo")
        return v
    }

    private suspend fun log(s: Session, action: String, patientId: String) = audit.log(s.staffId, action, "patient", patientId)

    // ---------- Growth ----------

    fun observeGrowth(patientId: String): Flow<List<GrowthPoint>> = flow {
        val (_, p) = requireView(patientId)
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        val sex = Sex.valueOf(p.sex)
        val gw = p.gestationalAgeWeeks
        emitAll(
            dao.observeGrowth(patientId).map { rows ->
                rows.map { r ->
                    val g = r.g
                    val date = LocalDate.ofEpochDay(g.measuredOn)
                    val age = ChronoUnit.DAYS.between(dob, date)
                    val method = g.lengthMethod?.let { LengthMethod.valueOf(it) }
                    val bmi = if (g.weightKg != null && g.lengthCm != null && g.lengthCm > 0.0) {
                        com.medinest.professional.core.model.Bmi.compute(g.weightKg, g.lengthCm)
                    } else null
                    val a = buildMap {
                        g.weightKg?.let { v ->
                            who.assess(GrowthIndicator.WEIGHT_FOR_AGE, sex, age, v, gestationalAgeWeeks = gw)?.let { put(GrowthIndicator.WEIGHT_FOR_AGE, it) }
                            who.assess(GrowthIndicator.WEIGHT_FOR_AGE_5_10, sex, age, v)?.let { put(GrowthIndicator.WEIGHT_FOR_AGE_5_10, it) }
                        }
                        g.lengthCm?.let { v ->
                            who.assess(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, sex, age, v, method, gw)?.let { put(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, it) }
                            who.assess(GrowthIndicator.HEIGHT_FOR_AGE_5_19, sex, age, v)?.let { put(GrowthIndicator.HEIGHT_FOR_AGE_5_19, it) }
                        }
                        g.headCircumferenceCm?.let { v ->
                            who.assess(GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE, sex, age, v, gestationalAgeWeeks = gw)?.let { put(GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE, it) }
                        }
                        bmi?.let { v ->
                            who.assess(GrowthIndicator.BMI_FOR_AGE_0_5, sex, age, v, method, gw)?.let { put(GrowthIndicator.BMI_FOR_AGE_0_5, it) }
                            who.assess(GrowthIndicator.BMI_FOR_AGE_5_19, sex, age, v)?.let { put(GrowthIndicator.BMI_FOR_AGE_5_19, it) }
                        }
                    }
                    GrowthPoint(g.id, date, age, g.weightKg, g.lengthCm, method, g.headCircumferenceCm, r.byName, a)
                }
            },
        )
    }

    suspend fun addGrowth(patientId: String, input: GrowthInput) {
        val (s, p) = requireRecord(patientId)
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        if (input.measuredOn.isBefore(dob)) throw ValidationException("measuredOn", "Before date of birth")
        if (input.measuredOn.isAfter(LocalDate.now(clock))) throw ValidationException("measuredOn", "Cannot be in the future")
        val w = num(input.weightKg, "weightKg", 0.3..150.0)
        val l = num(input.lengthCm, "lengthCm", 30.0..220.0)
        val h = num(input.headCm, "headCm", 20.0..70.0)
        if (w == null && l == null && h == null) throw ValidationException("weightKg", "Enter at least one measurement")
        tx.run {
            dao.insertGrowth(
                GrowthMeasurementEntity(
                    UUID.randomUUID().toString(), patientId, input.measuredOn.toEpochDay(), w, l, l?.let { input.lengthMethod.name }, h,
                    Validators.optionalText(input.notes, 300), false, clock.millis(), s.staffId,
                ),
            )
            log(s, "GROWTH_RECORDED", patientId)
        }
    }

    // ---------- Feeding / sleep / digestion ----------

    fun observeFeeding(patientId: String): Flow<List<FeedingLog>> = flow {
        requireView(patientId)
        emitAll(dao.observeFeeding(patientId).map { l ->
            l.map {
                FeedingLog(
                    it.id, Instant.ofEpochMilli(it.fedAt), FeedType.valueOf(it.feedType),
                    it.side?.let { s -> BreastSide.valueOf(s) }, it.durationMin, it.quantityMl, it.notes,
                    it.foodItem, it.quantityUnit,
                    runCatching { EntrySource.valueOf(it.recordedSource) }.getOrDefault(EntrySource.CLINICIAN),
                )
            }
        })
    }

    suspend fun addFeeding(
        patientId: String,
        at: Instant,
        type: FeedType,
        side: BreastSide?,
        durationMin: String,
        quantityMl: String,
        notes: String,
        foodItem: String = "",
        quantityUnit: String = "",
        source: EntrySource = EntrySource.CLINICIAN,
    ) {
        val (s, _) = requireRecord(patientId)
        checkTime(at)
        val d = num(durationMin, "durationMin", 0.0..240.0)?.toInt()
        val q = num(quantityMl, "quantityMl", 0.0..2000.0)
        val cleanFood = Validators.optionalText(foodItem, 120)
        val cleanUnit = Validators.optionalText(quantityUnit, 24)
        val cleanNotes = Validators.optionalText(notes, 300)
        if (type == FeedType.BREAST && d == null) throw ValidationException("durationMin", "Enter the feeding duration")
        if (type in setOf(FeedType.FORMULA, FeedType.EXPRESSED_BREAST_MILK, FeedType.WATER) && q == null) throw ValidationException("quantityMl", "Enter the quantity")
        if (type == FeedType.SOLIDS && cleanFood == null && q == null && cleanNotes == null) {
            throw ValidationException("foodItem", "Enter the food item or portion")
        }
        tx.run {
            dao.insertFeeding(
                FeedingLogEntity(
                    UUID.randomUUID().toString(), patientId, at.toEpochMilli(), type.name,
                    side?.takeIf { type == FeedType.BREAST }?.name, d, q, cleanNotes, false,
                    clock.millis(), s.staffId, cleanFood, cleanUnit, source.name,
                ),
            )
            log(s, "FEEDING_RECORDED", patientId)
        }
    }

    fun observeSleep(patientId: String): Flow<List<SleepLog>> = flow {
        requireView(patientId)
        emitAll(dao.observeSleep(patientId).map { l ->
            l.map {
                SleepLog(
                    it.id, Instant.ofEpochMilli(it.startAt), Instant.ofEpochMilli(it.endAt),
                    SleepKind.valueOf(it.sleepKind), it.notes, it.wakeCount,
                    it.quality?.let { q -> runCatching { SleepQuality.valueOf(q) }.getOrNull() },
                    runCatching { EntrySource.valueOf(it.recordedSource) }.getOrDefault(EntrySource.CLINICIAN),
                )
            }
        })
    }

    suspend fun addSleep(
        patientId: String,
        start: Instant,
        end: Instant,
        kind: SleepKind,
        notes: String,
        wakeCount: Int? = null,
        quality: SleepQuality? = null,
        source: EntrySource = EntrySource.CLINICIAN,
    ) {
        val (s, _) = requireRecord(patientId)
        checkTime(end, "end")
        if (kind == SleepKind.WAKE_PERIOD) {
            if (end.isBefore(start)) throw ValidationException("end", "End time cannot be before start")
            if (Duration.between(start, end).toHours() >= 12) throw ValidationException("end", "Wake period cannot exceed 12 hours")
        } else {
            if (!end.isAfter(start)) throw ValidationException("end", "Wake-up must be after sleep start")
            if (Duration.between(start, end).toHours() >= 24) throw ValidationException("end", "A single sleep cannot exceed 24 hours")
        }
        if (wakeCount != null && wakeCount !in 0..30) throw ValidationException("wakeCount", "Wake count must be 0–30")
        tx.run {
            dao.insertSleep(
                SleepLogEntity(
                    UUID.randomUUID().toString(), patientId, start.toEpochMilli(), end.toEpochMilli(),
                    kind.name, Validators.optionalText(notes, 300), false, clock.millis(), s.staffId,
                    wakeCount, quality?.name, source.name,
                ),
            )
            log(s, "SLEEP_RECORDED", patientId)
        }
    }

    fun observeActiveSleepTimer(patientId: String): Flow<ActiveSleepTimer?> = flow {
        requireView(patientId)
        val c = careDao ?: return@flow emit(null)
        emitAll(c.observeSleepTimer(patientId).map { t ->
            t?.let {
                ActiveSleepTimer(
                    it.patientId, SleepKind.valueOf(it.sleepKind), Instant.ofEpochMilli(it.startedAt),
                    runCatching { EntrySource.valueOf(it.recordedSource) }.getOrDefault(EntrySource.CLINICIAN), it.notes,
                )
            }
        })
    }

    suspend fun startSleepTimer(patientId: String, kind: SleepKind, source: EntrySource = EntrySource.CAREGIVER, notes: String = "") {
        val (s, _) = requireRecord(patientId)
        if (kind == SleepKind.WAKE_PERIOD) throw ValidationException("sleepKind", "Timer tracks nap or night sleep")
        val c = careDao ?: throw ConflictException("Sleep timer unavailable")
        tx.run {
            c.upsertSleepTimer(ActiveSleepTimerEntity(patientId, kind.name, clock.millis(), source.name, Validators.optionalText(notes, 300), s.staffId))
            log(s, "SLEEP_TIMER_STARTED", patientId)
        }
    }

    suspend fun stopSleepTimer(patientId: String, wakeCount: Int? = null, quality: SleepQuality? = null) {
        val (s, _) = requireRecord(patientId)
        val c = careDao ?: throw ConflictException("Sleep timer unavailable")
        val timer = c.getSleepTimer(patientId) ?: throw ConflictException("No active sleep timer")
        val now = clock.millis()
        val end = if (now > timer.startedAt) now else timer.startedAt + 60_000L
        if (wakeCount != null && wakeCount !in 0..30) throw ValidationException("wakeCount", "Wake count must be 0–30")
        tx.run {
            dao.insertSleep(
                SleepLogEntity(
                    UUID.randomUUID().toString(), patientId, timer.startedAt, end,
                    timer.sleepKind, timer.notes, false, now, s.staffId,
                    wakeCount, quality?.name, timer.recordedSource,
                ),
            )
            c.clearSleepTimer(patientId)
            log(s, "SLEEP_RECORDED", patientId)
        }
    }

    suspend fun cancelSleepTimer(patientId: String) {
        val (s, _) = requireRecord(patientId)
        val c = careDao ?: return
        tx.run {
            c.clearSleepTimer(patientId)
            log(s, "SLEEP_TIMER_CANCELLED", patientId)
        }
    }

    fun observeDigestion(patientId: String): Flow<List<DigestionLog>> = flow {
        requireView(patientId)
        emitAll(dao.observeDigestion(patientId).map { l -> l.map { DigestionLog(it.id, Instant.ofEpochMilli(it.occurredAt), DigestionEvent.valueOf(it.eventKind), it.stoolConsistency?.let { c -> StoolConsistency.valueOf(c) }, it.stoolColor, it.notes) } })
    }

    suspend fun addDigestion(patientId: String, at: Instant, event: DigestionEvent, consistency: StoolConsistency?, color: String, notes: String) {
        val (s, _) = requireRecord(patientId)
        checkTime(at)
        val stoolLike = event == DigestionEvent.STOOL || event == DigestionEvent.DIARRHEA
        tx.run {
            dao.insertDigestion(
                DigestionLogEntity(UUID.randomUUID().toString(), patientId, at.toEpochMilli(), event.name, consistency?.takeIf { stoolLike }?.name,
                    Validators.optionalText(color, 40)?.takeIf { stoolLike }, Validators.optionalText(notes, 300), false, clock.millis(), s.staffId),
            )
            log(s, "DIGESTION_RECORDED", patientId)
        }
    }

    /** Marks a feeding/sleep/digestion/growth entry as entered in error. */
    suspend fun markInError(patientId: String, kind: String, id: String) {
        val (s, _) = requireRecord(patientId)
        val n = when (kind) {
            "feeding" -> dao.feedingInError(id, patientId)
            "sleep" -> dao.sleepInError(id, patientId)
            "digestion" -> dao.digestionInError(id, patientId)
            "growth" -> dao.growthInError(id, patientId)
            else -> 0
        }
        if (n != 1) throw ConflictException("Entry not found")
        log(s, "PEDIATRIC_ENTRY_IN_ERROR", patientId)
    }

    // ---------- Vaccinations and milestones ----------

    fun observeVaccinations(patientId: String): Flow<List<Vaccination>> = flow {
        requireView(patientId)
        emitAll(dao.observeVaccinations(patientId).map { l -> l.map {
            Vaccination(it.id, it.vaccineName, it.doseLabel, VaccineStatus.valueOf(it.status), it.givenOn?.let(LocalDate::ofEpochDay), it.dueOn?.let(LocalDate::ofEpochDay), it.lotNumber, it.site, it.notes)
        } })
    }

    /** Adds the Pakistan EPI doses not recorded yet as due, dated from the child's birth. Returns how many were added. */
    suspend fun addEpiSchedule(patientId: String): Int {
        val (s, p) = requireRecord(patientId)
        val dob = LocalDate.ofEpochDay(p.dateOfBirthEpochDay)
        val missing = com.medinest.professional.core.model.EpiSchedulePakistan.missing(dob, dao.vaccinations(patientId).map { it.vaccineName to it.doseLabel })
        if (missing.isEmpty()) return 0
        tx.run {
            missing.forEach { (d, due) ->
                dao.insertVaccination(VaccinationEntity(UUID.randomUUID().toString(), patientId, d.vaccine, d.dose, VaccineStatus.DUE.name,
                    null, due.toEpochDay(), null, null, "Pakistan EPI schedule", clock.millis(), s.staffId))
            }
            log(s, "VACCINATION_SCHEDULE_ADDED", patientId)
        }
        activity?.ensureWatcher()
        return missing.size
    }

    suspend fun addVaccination(patientId: String, vaccine: String, dose: String, status: VaccineStatus, givenOn: LocalDate?, dueOn: LocalDate?, lot: String, site: String, notes: String) {
        val (s, p) = requireRecord(patientId)
        val name = Validators.requireName("vaccine", vaccine)
        if (status == VaccineStatus.GIVEN) {
            if (givenOn == null) throw ValidationException("givenOn", "Enter the date given")
            if (givenOn.isAfter(LocalDate.now(clock))) throw ValidationException("givenOn", "Cannot be in the future")
            if (givenOn.isBefore(LocalDate.ofEpochDay(p.dateOfBirthEpochDay))) throw ValidationException("givenOn", "Before date of birth")
        }
        if (status == VaccineStatus.DUE && dueOn == null) throw ValidationException("dueOn", "Enter the due date")
        tx.run {
            dao.insertVaccination(
                VaccinationEntity(UUID.randomUUID().toString(), patientId, name, Validators.optionalText(dose, 40), status.name,
                    givenOn?.toEpochDay(), dueOn?.toEpochDay(), Validators.optionalText(lot, 60), Validators.optionalText(site, 60),
                    Validators.optionalText(notes, 300), clock.millis(), s.staffId),
            )
            log(s, "VACCINATION_RECORDED", patientId)
        }
        if (status == VaccineStatus.DUE) activity?.ensureWatcher()
    }

    suspend fun markVaccineGiven(id: String, givenOn: LocalDate, lot: String, site: String) {
        val v = dao.getVaccination(id) ?: throw ConflictException("Vaccination not found")
        val (s, _) = requireRecord(v.patientId)
        if (givenOn.isAfter(LocalDate.now(clock))) throw ValidationException("givenOn", "Cannot be in the future")
        tx.run {
            dao.updateVaccination(id, VaccineStatus.GIVEN.name, givenOn.toEpochDay(), Validators.optionalText(lot, 60), Validators.optionalText(site, 60))
            log(s, "VACCINATION_GIVEN", v.patientId)
        }
    }

    fun observeMilestones(patientId: String): Flow<List<Milestone>> = flow {
        requireView(patientId)
        emitAll(dao.observeMilestones(patientId).map { l -> l.map { Milestone(it.id, MilestoneDomain.valueOf(it.domain), it.description, it.achievedOn?.let(LocalDate::ofEpochDay), it.notes) } })
    }

    suspend fun addMilestone(patientId: String, domain: MilestoneDomain, description: String, achievedOn: LocalDate?, notes: String) {
        val (s, _) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        val d = Validators.requireName("description", description)
        if (achievedOn != null && achievedOn.isAfter(LocalDate.now(clock))) throw ValidationException("achievedOn", "Cannot be in the future")
        tx.run {
            dao.insertMilestone(MilestoneEntity(UUID.randomUUID().toString(), patientId, domain.name, d, achievedOn?.toEpochDay(), Validators.optionalText(notes, 300), clock.millis(), s.staffId))
            log(s, "MILESTONE_RECORDED", patientId)
        }
    }

    fun whoTables() = who
}
