package com.medinest.professional.core.data

import com.medinest.professional.core.model.SupplyForecast
import kotlinx.coroutines.launch
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.medinest.professional.MainActivity
import com.medinest.professional.R
import com.medinest.professional.core.database.dao.ActivityDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientQueries
import com.medinest.professional.core.database.entity.MedicationDoseLogEntity
import com.medinest.professional.core.database.entity.MedicationReminderEntity
import com.medinest.professional.core.database.entity.PatientAlertPrefsEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ActivityItem
import com.medinest.professional.core.model.ActivityKind
import com.medinest.professional.core.model.AdherenceSummary
import com.medinest.professional.core.model.AlertPrefs
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DailyAdherencePoint
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.MealRelation
import com.medinest.professional.core.model.MedForm
import com.medinest.professional.core.model.MedicationAdherence
import com.medinest.professional.core.model.MedicationReminder
import com.medinest.professional.core.model.MedicationScheduleType
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ReminderSchedule
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Patient activity feed, recurring medication reminders, snooze/adherence, and per-patient alerts. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ActivityRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ActivityDao,
    private val patients: PatientDao,
    private val meds: MedicationDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner?,
    private val clock: Clock,
) {
    constructor(
        context: Context,
        dao: ActivityDao,
        patients: PatientDao,
        meds: MedicationDao,
        sessions: SessionManager,
        audit: AuditLogger,
        clock: Clock,
    ) : this(context, dao, patients, meds, sessions, audit, null, clock)
    private fun zone(): ZoneId = clock.zone

    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Session {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s
    }

    /** Kinds this user may see: reports need document access; visits, AI and medicines need clinical access. */
    private fun visible(s: Session, k: ActivityKind): Boolean = when (k) {
        ActivityKind.LAB, ActivityKind.DOCUMENT -> s.has(Permission.VIEW_DOCUMENTS)
        ActivityKind.CONSULT, ActivityKind.AI, ActivityKind.CARE_PLAN -> s.has(Permission.VIEW_CLINICAL_NOTES)
        ActivityKind.MATERNAL, ActivityKind.WELLNESS -> false // Handled through consent-gated CareExpansionRepository
        else -> s.has(Permission.VIEW_CLINICAL_NOTES) || s.has(Permission.RECORD_VITALS)
    }

    fun feed(patientId: String, limit: Int = 150): Flow<List<ActivityItem>> = flow {
        val s = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(dao.observeFeed(listOf(patientId), limit).map { rows -> rows.mapNotNull { it.toItem(s, null) } })
    }

    /** Latest activity across the patients this user may open (most recently registered 50, to keep the query small). */
    fun clinicFeed(limit: Int = 8): Flow<List<ActivityItem>> = flow {
        val s = sessions.current() ?: return@flow emit(emptyList())
        if (!s.has(Permission.VIEW_CLINICAL_NOTES) && !s.has(Permission.RECORD_VITALS)) return@flow emit(emptyList())
        val q = PatientQueries.list(s.clinicId, restrictedStaffId(s), null, null, null, null, null, null, null, "NEWEST")
        emitAll(patients.observeList(q).flatMapLatest { list ->
            // FEED has 18 UNION branches binding every id: 40 ids = 720 parameters, safely under SQLite's 999 limit
            // on older Android even if more branches are added.
            val names = list.take(40).associate { it.patient.id to it.patient.fullName }
            if (names.isEmpty()) flow { emit(emptyList()) }
            else dao.observeFeed(names.keys.toList(), limit).map { rows -> rows.mapNotNull { it.toItem(s, names[it.patientId]) } }
        })
    }

    private fun com.medinest.professional.core.database.entity.ActivityRow.toItem(s: Session, name: String?): ActivityItem? {
        val k = ActivityKind.entries.firstOrNull { it.name == kind } ?: return null
        if (!visible(s, k)) return null
        return ActivityItem(k, refId, patientId, name, title, detail, Instant.ofEpochMilli(at))
    }

    // ---------- Medication reminders ----------

    fun reminders(patientId: String): Flow<List<MedicationReminder>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(combine(dao.observeReminders(patientId), meds.observePatientMedications(patientId)) { rs, all ->
            val ms = all.filter { it.status == "ACTIVE" }
            val names = ms.associate { it.id to it.medicineName }
            rs.mapNotNull { r -> names[r.patientMedicationId]?.let { r.toModel(it) } }
        })
    }

    /** Today's doses with what was recorded for each. */
    fun today(patientId: String): Flow<List<DoseSlot>> = slotsForDate(patientId, LocalDate.now(clock))

    /** Scheduled doses for any local calendar day [day], respecting recurring schedules and snoozes. */
    fun slotsForDate(patientId: String, day: LocalDate): Flow<List<DoseSlot>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        emitAll(combine(reminders(patientId), dao.observeDoses(patientId, from)) { rs, logs ->
            rs.filter { it.active }.flatMap { r ->
                ReminderSchedule.slots(r, day, zone()).map { at ->
                    val log = logs.firstOrNull { it.reminderId == r.id && it.scheduledAt == at.toEpochMilli() }
                    DoseSlot(
                        reminderId = r.id,
                        medicationId = r.medicationId,
                        medicine = r.medicine,
                        at = at,
                        outcome = log?.outcome,
                        mealRelation = r.mealRelation,
                        medForm = r.medForm,
                        doseLabel = r.doseLabel,
                        snoozedUntil = log?.snoozedUntil?.let(Instant::ofEpochMilli),
                        snoozeMinutes = r.snoozeMinutes,
                        source = log?.recordedSource?.let { runCatching { EntrySource.valueOf(it) }.getOrDefault(EntrySource.CLINICIAN) } ?: EntrySource.CLINICIAN,
                    )
                }
            }.sortedBy { it.effectiveAt }
        })
    }

    /** Deterministic medication adherence summary over the last [days] days (including today). */
    fun adherence(patientId: String, days: Int = 7): Flow<AdherenceSummary> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val today = LocalDate.now(clock)
        val fromDay = today.minusDays((days - 1).coerceAtLeast(0).toLong())
        val fromMillis = fromDay.atStartOfDay(zone()).toInstant().toEpochMilli()
        emitAll(combine(reminders(patientId), dao.observeDoses(patientId, fromMillis)) { rs, logs ->
            val now = clock.instant()
            val allSlots = (0 until days).flatMap { offset ->
                val day = fromDay.plusDays(offset.toLong())
                rs.filter { it.active }.flatMap { r ->
                    ReminderSchedule.slots(r, day, zone()).map { at ->
                        val log = logs.firstOrNull { it.reminderId == r.id && it.scheduledAt == at.toEpochMilli() }
                        DoseSlot(
                            r.id, r.medicationId, r.medicine, at, log?.outcome,
                            r.mealRelation, r.medForm, r.doseLabel,
                            log?.snoozedUntil?.let(Instant::ofEpochMilli), r.snoozeMinutes,
                        )
                    }
                }
            }
            MedicationAdherence.summarize(allSlots, now)
        })
    }

    fun dailyAdherence(patientId: String, days: Int = 7): Flow<List<DailyAdherencePoint>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val today = LocalDate.now(clock)
        val fromDay = today.minusDays((days - 1).coerceAtLeast(0).toLong())
        val fromMillis = fromDay.atStartOfDay(zone()).toInstant().toEpochMilli()
        emitAll(combine(reminders(patientId), dao.observeDoses(patientId, fromMillis)) { rs, logs ->
            val logMap = logs.mapNotNull { l ->
                DoseOutcome.parse(l.outcome)?.let { (l.reminderId to l.scheduledAt) to it }
            }.toMap()
            MedicationAdherence.dailyBreakdown(rs, logMap, fromDay, today, zone(), clock.instant())
        })
    }

    /** Sets (or clears, with an empty list) the daily reminder times for one current medicine. */
    suspend fun setReminder(patientId: String, medicationId: String, times: List<LocalTime>) {
        saveReminderSchedule(
            patientId = patientId,
            medicationId = medicationId,
            times = times,
            scheduleType = MedicationScheduleType.DAILY,
            daysOfWeek = emptySet(),
            intervalDays = null,
            anchorDate = LocalDate.now(clock),
            mealRelation = MealRelation.NONE,
            medForm = MedForm.PILL,
            doseLabel = null,
            snoozeMinutes = 15,
        )
    }

    /** Configures a full recurring reminder schedule (times, days/interval, meal relation, form, snooze). */
    suspend fun saveReminderSchedule(
        patientId: String,
        medicationId: String,
        times: List<LocalTime>,
        scheduleType: MedicationScheduleType = MedicationScheduleType.DAILY,
        daysOfWeek: Set<DayOfWeek> = emptySet(),
        intervalDays: Int? = null,
        anchorDate: LocalDate? = null,
        mealRelation: MealRelation = MealRelation.NONE,
        medForm: MedForm = MedForm.PILL,
        doseLabel: String? = null,
        snoozeMinutes: Int = 15,
    ) {
        val s = requirePatient(patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        if (times.size > 8) throw ValidationException("times", "At most 8 times a day")
        if (scheduleType == MedicationScheduleType.WEEKDAYS && times.isNotEmpty() && daysOfWeek.isEmpty()) {
            throw ValidationException("daysOfWeek", "Select at least one day")
        }
        if (scheduleType == MedicationScheduleType.INTERVAL_DAYS && (intervalDays == null || intervalDays !in 1..90)) {
            throw ValidationException("intervalDays", "Choose an interval between 1 and 90 days")
        }
        if (snoozeMinutes !in 5..120) throw ValidationException("snoozeMinutes", "Snooze must be 5–120 minutes")
        val existing = dao.observeReminders(patientId).first().firstOrNull { it.patientMedicationId == medicationId }
        val r = MedicationReminderEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            patientId = patientId,
            patientMedicationId = medicationId,
            times = ReminderSchedule.format(times),
            active = times.isNotEmpty(),
            createdAt = existing?.createdAt ?: clock.millis(),
            createdBy = existing?.createdBy ?: s.staffId,
            scheduleType = scheduleType.name,
            daysOfWeek = if (scheduleType == MedicationScheduleType.WEEKDAYS) ReminderSchedule.formatDays(daysOfWeek) else null,
            intervalDays = if (scheduleType == MedicationScheduleType.INTERVAL_DAYS) intervalDays else null,
            anchorDate = if (scheduleType == MedicationScheduleType.INTERVAL_DAYS) (anchorDate ?: LocalDate.now(clock)).toEpochDay() else null,
            mealRelation = mealRelation.name,
            medForm = medForm.name,
            doseLabel = Validators.optionalText(doseLabel, 40),
            snoozeMinutes = snoozeMinutes,
        )
        dao.upsertReminder(r)
        if (dao.prefs(patientId) == null) savePrefsInternal(patientId, AlertPrefs())
        audit.log(s.staffId, if (times.isEmpty()) "MED_REMINDER_OFF" else "MED_REMINDER_SET", "patient", patientId)
        schedule(r)
    }

    /** Records a dose as given/taken or skipped. Only signed-in staff can do this (never from a notification action). */
    suspend fun recordDose(slot: DoseSlot, patientId: String, given: Boolean) {
        recordDoseOutcome(slot, patientId, if (given) DoseOutcome.TAKEN else DoseOutcome.SKIPPED)
    }

    /** Records TAKEN, SKIPPED, or SNOOZED for a scheduled dose; decrements remaining doses on TAKEN when tracked. */
    suspend fun recordDoseOutcome(
        slot: DoseSlot,
        patientId: String,
        outcome: DoseOutcome,
        source: EntrySource = EntrySource.CLINICIAN,
        notes: String = "",
    ) {
        val s = requirePatient(patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        writeDose(slot, patientId, outcome, source, notes, s.staffId)
    }

    /**
     * Taken / Skip / Snooze pressed on a reminder notification. The app may be locked, so there is no session; the
     * notification itself is the proof (it is private on the lock screen), and the entry is marked as caregiver-entered.
     * Returns false when the dose was already recorded or the reminder no longer exists.
     */
    internal suspend fun recordFromAlert(reminderId: String, at: Long, outcome: DoseOutcome): Boolean {
        val r = dao.reminder(reminderId) ?: return false
        val slot = DoseSlot(r.id, r.patientMedicationId, "", Instant.ofEpochMilli(at), null, snoozeMinutes = r.snoozeMinutes)
        return runCatching { writeDose(slot, r.patientId, outcome, EntrySource.CAREGIVER, "", ALERT_ACTOR) }.isSuccess
    }

    private suspend fun writeDose(slot: DoseSlot, patientId: String, outcome: DoseOutcome, source: EntrySource, notes: String, actorId: String) {
        val scheduledMs = slot.at.toEpochMilli()
        val existing = dao.findDose(slot.reminderId, scheduledMs)
        if (existing != null && DoseOutcome.parse(existing.outcome) != DoseOutcome.SNOOZED) {
            throw ConflictException("This dose is already recorded")
        }
        // Taken or skipped may be marked early for any dose today (people take the morning pill early); a snooze, or
        // a dose on a later day, only once it is within the hour.
        val laterDay = slot.at.atZone(zone()).toLocalDate().isAfter(clock.instant().atZone(zone()).toLocalDate())
        if (slot.at.isAfter(clock.instant().plusSeconds(3600)) && (outcome == DoseOutcome.SNOOZED || laterDay)) {
            throw ValidationException("time", "This dose is not due yet")
        }
        val snoozedUntil = if (outcome == DoseOutcome.SNOOZED) clock.instant().plusSeconds(slot.snoozeMinutes * 60L) else null
        val cleanNotes = Validators.optionalText(notes, 200)
        val entity = MedicationDoseLogEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            patientId = patientId,
            reminderId = slot.reminderId,
            patientMedicationId = slot.medicationId,
            scheduledAt = scheduledMs,
            outcome = outcome.name,
            recordedAt = clock.millis(),
            recordedBy = actorId,
            snoozedUntil = snoozedUntil?.toEpochMilli(),
            notes = cleanNotes,
            recordedSource = source.name,
        )
        val write: suspend () -> Unit = {
            if (existing == null) dao.insertDose(entity) else dao.updateDose(entity)
            if (outcome == DoseOutcome.TAKEN) {
                meds.getPatientMedication(slot.medicationId)?.let { m ->
                    val rem = m.remainingDoses
                    if (rem != null && rem > 0) {
                        meds.updatePatientMedication(m.copy(remainingDoses = rem - 1))
                    }
                }
            }
            val auditAction = when (outcome) {
                DoseOutcome.TAKEN -> "DOSE_TAKEN"
                DoseOutcome.SKIPPED -> "DOSE_SKIPPED"
                DoseOutcome.SNOOZED -> "DOSE_SNOOZED"
            }
            audit.log(actorId, auditAction, "patient", patientId)
        }
        if (tx != null) tx.run(write) else write()
        MedicineWidget.refresh(context)
        if (snoozedUntil != null) {
            scheduleSnooze(slot.reminderId, scheduledMs, snoozedUntil)
        } else {
            WorkManager.getInstance(context).cancelUniqueWork("med-snooze-${slot.reminderId}-$scheduledMs")
        }
    }

    private fun scheduleSnooze(reminderId: String, scheduledMs: Long, fireAt: Instant) {
        val delay = (fireAt.toEpochMilli() - clock.millis()).coerceAtLeast(0L)
        WorkManager.getInstance(context).enqueueUniqueWork(
            "med-snooze-$reminderId-$scheduledMs",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<MedicationReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("id" to reminderId, "at" to scheduledMs, "snoozed" to true))
                .build(),
        )
    }

    private fun schedule(r: MedicationReminderEntity) {
        val wm = WorkManager.getInstance(context)
        val name = "med-reminder-${r.id}"
        val next = if (r.active) ReminderSchedule.next(r.toModel(""), clock.instant(), zone()) else null
        if (next == null) { wm.cancelUniqueWork(name); return }
        wm.enqueueUniqueWork(
            name,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<MedicationReminderWorker>()
                .setInitialDelay((next.toEpochMilli() - clock.millis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("id" to r.id, "at" to next.toEpochMilli()))
                .build(),
        )
    }

    internal suspend fun rescheduleAll() {
        dao.activeReminders().forEach { schedule(it) }
        rescheduleSnoozes()
        ensureWatcher()
    }

    internal suspend fun rescheduleSnoozes() {
        dao.pendingSnoozes(clock.millis()).forEach { d ->
            val until = d.snoozedUntil?.let(Instant::ofEpochMilli) ?: return@forEach
            scheduleSnooze(d.reminderId, d.scheduledAt, until)
        }
    }
    internal suspend fun reminderInternal(id: String) = dao.reminder(id)
    internal suspend fun scheduleNext(id: String) { dao.reminder(id)?.let { schedule(it) } }

    // ---------- Alerts ----------

    fun prefs(patientId: String): Flow<AlertPrefs?> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(dao.observePrefs(patientId).map {
            it?.let { p ->
                AlertPrefs(
                    muted = p.muted,
                    medications = p.medications,
                    reports = p.reports,
                    feedIntervalMin = p.feedIntervalMin,
                    refillAlerts = p.refillAlerts,
                    feedingReminderTimes = ReminderSchedule.parse(p.feedingReminderTimes.orEmpty()),
                )
            }
        })
    }

    suspend fun savePrefs(patientId: String, p: AlertPrefs) {
        val s = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        if (p.feedIntervalMin != null && p.feedIntervalMin !in 30..720) throw ValidationException("feed", "Choose between 30 minutes and 12 hours")
        if (p.feedingReminderTimes.size > 12) throw ValidationException("feedingReminderTimes", "At most 12 feeding reminder times")
        savePrefsInternal(patientId, p)
        audit.log(s.staffId, "PATIENT_ALERTS_UPDATED", "patient", patientId)
    }

    private suspend fun savePrefsInternal(patientId: String, p: AlertPrefs) {
        val old = dao.prefs(patientId)
        dao.upsertPrefs(
            PatientAlertPrefsEntity(
                patientId = patientId,
                muted = p.muted,
                medications = p.medications,
                reports = p.reports,
                feedIntervalMin = p.feedIntervalMin,
                reportsSeenAt = old?.reportsSeenAt ?: clock.millis(),
                feedAlertedFor = old?.feedAlertedFor,
                updatedAt = clock.millis(),
                refillAlerts = p.refillAlerts,
                feedingReminderTimes = ReminderSchedule.format(p.feedingReminderTimes).ifEmpty { null },
            ),
        )
        ensureWatcher()
    }

    fun ensureWatcher() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "activity-watcher",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ActivityWatcherWorker>(15, TimeUnit.MINUTES).build(),
        )
    }

    /** Set by Hilt after construction; null in tests that build the repository by hand. */
    @set:javax.inject.Inject var vaccines: com.medinest.professional.core.database.dao.PediatricDao? = null

    /** Vaccine reminders: a week before, the day before and on the due date of each dose still due. */
    private suspend fun vaccineReminders(patientId: String, name: String, notify: (String, String, String, Int) -> Unit) {
        val dao = vaccines ?: return
        val today = LocalDate.now(clock.withZone(zone()))
        val sent = context.getSharedPreferences("vaccine_alerts", android.content.Context.MODE_PRIVATE)
        for (v in dao.dueVaccinations(patientId, today.toEpochDay(), today.plusDays(7).toEpochDay())) {
            val due = LocalDate.ofEpochDay(v.dueOn ?: continue)
            val daysBefore = java.time.temporal.ChronoUnit.DAYS.between(today, due)
            val point = com.medinest.professional.core.model.EpiSchedulePakistan.REMIND_DAYS_BEFORE.filter { daysBefore <= it }.minOrNull() ?: continue
            val key = "${v.id}:$point"
            if (sent.getBoolean(key, false)) continue
            sent.edit().putBoolean(key, true).apply()
            val what = v.vaccineName + (v.doseLabel?.let { " ($it)" } ?: "")
            val text = when (daysBefore) {
                0L -> context.getString(R.string.alert_vaccine_today, what)
                1L -> context.getString(R.string.alert_vaccine_tomorrow, what)
                else -> context.getString(R.string.alert_vaccine_soon, what, daysBefore.toInt())
            }
            notify(patientId, context.getString(R.string.alert_vaccine_title, name), text, key.hashCode())
        }
    }

    /** Days of supply left for each tracked medicine of [patientId] (medicine id to days), from its active reminders. */
    internal suspend fun supplyDays(patientId: String): Map<String, Int> {
        val perDay = dao.activeRemindersFor(patientId).groupBy { it.patientMedicationId }.mapValues { (_, rs) ->
            rs.sumOf { r -> SupplyForecast.dosesPerDay(ReminderSchedule.parse(r.times).size, r.scheduleType, ReminderSchedule.parseDays(r.daysOfWeek).size, r.intervalDays) }
        }
        return meds.activeMedications(patientId).mapNotNull { m ->
            val left = m.remainingDoses ?: return@mapNotNull null
            SupplyForecast.daysLeft(left, perDay[m.id] ?: 0.0)?.let { m.id to it }
        }.toMap()
    }

    /**
     * Today's medicines across everyone, for the home-screen widget. Read without a session (the widget lives
     * outside the app); only first names and medicine names are returned.
     */
    internal suspend fun widgetToday(): MedicineWidget.Today {
        val z = zone()
        val now = clock.instant()
        val day = now.atZone(z).toLocalDate()
        val slots = mutableListOf<MedicineWidget.Dose>()
        for ((pid, rs) in dao.activeReminders().groupBy { it.patientId }) {
            val p = patients.getById(pid) ?: continue
            if (p.isArchived) continue
            val prefs = dao.prefs(pid)
            if (prefs != null && (prefs.muted || !prefs.medications)) continue
            val names = meds.activeMedications(pid).associate { it.id to it.medicineName }
            for (r in rs) {
                val med = names[r.patientMedicationId] ?: continue
                for (at in ReminderSchedule.slots(r.toModel(med), day, z)) {
                    val outcome = DoseOutcome.parse(dao.findDose(r.id, at.toEpochMilli())?.outcome)
                    slots += MedicineWidget.Dose(r.id, at.toEpochMilli(), p.fullName.substringBefore(' '), med,
                        outcome == DoseOutcome.TAKEN || outcome == DoseOutcome.SKIPPED)
                }
            }
        }
        slots.sortBy { it.at }
        return MedicineWidget.Today(slots.count { it.done }, slots.size, slots.firstOrNull { !it.done })
    }

    /** How many active medicines of [patientId] have no reminder set (for the "set up a reminder" prompt). */
    fun medicinesWithoutReminder(patientId: String): Flow<Int> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(dao.observeReminders(patientId).map { rs ->
            val covered = rs.filter { it.active }.map { it.patientMedicationId }.toSet()
            meds.activeMedications(patientId).count { it.id !in covered }
        })
    }

    /** Days of supply left per medicine, refreshed whenever reminders or recorded doses change. */
    fun observeSupplyDays(patientId: String): Flow<Map<String, Int>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(combine(dao.observeReminders(patientId), dao.observeAllDoses(patientId)) { _, _ -> supplyDays(patientId) })
    }

    /** Pill countdown: one notice at 7, 3 and 1 days of supply left; starts over after a refill. */
    private suspend fun supplyCountdown(patientId: String, name: String, notify: (String, String, String, Int) -> Unit) {
        val sent = context.getSharedPreferences("supply_countdown", android.content.Context.MODE_PRIVATE)
        val byId = meds.activeMedications(patientId).associateBy { it.id }
        for ((medId, days) in supplyDays(patientId)) {
            val last = sent.getInt(medId, -1).takeIf { it >= 0 }
            if (days > SupplyForecast.ALERT_DAYS.max()) { if (last != null) sent.edit().remove(medId).apply(); continue }
            val point = SupplyForecast.alertDue(days, last) ?: continue
            sent.edit().putInt(medId, point).apply()
            val med = byId[medId]?.medicineName ?: continue
            notify(patientId, context.getString(R.string.alert_supply_title, name),
                context.resources.getQuantityString(R.plurals.alert_supply_text, days, med, days), (medId + "supply").hashCode())
        }
    }

    /** Background check: new reports, overdue feeds, scheduled feeding times, and medication refill alerts. */
    internal suspend fun sweep(notify: (patientId: String, title: String, text: String, id: Int) -> Unit) {
        val now = clock.instant()
        for (p in dao.activePrefs()) {
            val patient = patients.getById(p.patientId) ?: continue
            var updated = p
            if (p.reports) {
                val n = dao.newReportsSince(p.patientId, p.reportsSeenAt)
                if (n > 0) notify(p.patientId, context.getString(R.string.alert_reports_title, patient.fullName), context.resources.getQuantityString(R.plurals.alert_reports_text, n, n), p.patientId.hashCode())
                updated = updated.copy(reportsSeenAt = now.toEpochMilli())
            }
            val last = dao.lastFeed(p.patientId)
            if (ReminderSchedule.feedOverdue(last?.id, last?.fedAt?.let(Instant::ofEpochMilli), p.feedIntervalMin, p.feedAlertedFor, now)) {
                val at = Instant.ofEpochMilli(last!!.fedAt).atZone(zone()).toLocalTime()
                notify(p.patientId, context.getString(R.string.alert_feed_title, patient.fullName), context.getString(R.string.alert_feed_text, "%02d:%02d".format(at.hour, at.minute)), p.patientId.hashCode() + 1)
                updated = updated.copy(feedAlertedFor = last.id)
            }
            val scheduledFeeds = ReminderSchedule.parse(p.feedingReminderTimes.orEmpty())
            if (scheduledFeeds.isNotEmpty()) {
                val due = ReminderSchedule.dueOccurrence(scheduledFeeds, now.atZone(zone()))
                val sent = context.getSharedPreferences("feed_schedule_alerts", android.content.Context.MODE_PRIVATE)
                val match = due?.takeIf { it != sent.getString(p.patientId, null) }?.let { java.time.LocalTime.parse(it.substringAfter('T')) }
                if (match != null) {
                    sent.edit().putString(p.patientId, due).apply()
                    notify(
                        p.patientId,
                        context.getString(R.string.alert_feed_scheduled_title, patient.fullName),
                        context.getString(R.string.alert_feed_scheduled_text, "%02d:%02d".format(match.hour, match.minute)),
                        (p.patientId + "feed-sched-${match.hour}:${match.minute}").hashCode(),
                    )
                }
            }
            if (p.refillAlerts) supplyCountdown(p.patientId, patient.fullName, notify)
            if (!p.muted) vaccineReminders(p.patientId, patient.fullName, notify)
            if (p.refillAlerts) {
                val lowMeds = meds.lowRefillMedications(p.patientId)
                // At most one refill reminder per patient per day (the check itself runs every 15 minutes).
                val refillSent = context.getSharedPreferences("refill_alerts", android.content.Context.MODE_PRIVATE)
                val today = now.atZone(zone()).toLocalDate().toString()
                if (lowMeds.isNotEmpty() && refillSent.getString(p.patientId, null) != today) {
                    refillSent.edit().putString(p.patientId, today).apply()
                    notify(
                        p.patientId,
                        context.getString(R.string.alert_refill_title, patient.fullName),
                        context.resources.getQuantityString(R.plurals.alert_refill_text, lowMeds.size, lowMeds.size, lowMeds.first().medicineName),
                        p.patientId.hashCode() + 2,
                    )
                }
            }
            if (updated != p) dao.upsertPrefs(updated)
        }
        // People whose alert settings were never saved get the defaults (on): medicine countdown and vaccine
        // reminders still go out. Anyone with saved settings, muted or not, was handled above.
        val saved = dao.allPrefsPatientIds().toSet()
        val today = LocalDate.now(clock.withZone(zone()))
        val unsaved = (dao.activeReminders().map { it.patientId } +
            (vaccines?.patientsWithDueVaccines(today.toEpochDay(), today.plusDays(7).toEpochDay()) ?: emptyList())).toSet() - saved
        for (pid in unsaved) {
            val patient = patients.getById(pid) ?: continue
            supplyCountdown(pid, patient.fullName, notify)
            vaccineReminders(pid, patient.fullName, notify)
        }
    }

    internal suspend fun medicationAlert(id: String, at: Long, isSnooze: Boolean = false, notify: (patientId: String, title: String, text: String, id: Int, dose: DoseAlert) -> Unit) {
        val r = dao.reminder(id)?.takeIf { it.active } ?: return
        val prefs = dao.prefs(r.patientId)
        if (prefs != null && (prefs.muted || !prefs.medications)) return
        val existing = dao.findDose(r.id, at)
        val outcome = DoseOutcome.parse(existing?.outcome)
        if (outcome == DoseOutcome.TAKEN || outcome == DoseOutcome.SKIPPED) return
        if (!isSnooze && outcome == DoseOutcome.SNOOZED) return
        val patient = patients.getById(r.patientId) ?: return
        val med = meds.activeMedications(r.patientId).firstOrNull { it.id == r.patientMedicationId } ?: return
        val nid = (r.id + at).hashCode()
        notify(r.patientId, context.getString(R.string.alert_dose_title, patient.fullName), context.getString(R.string.alert_dose_text, med.medicineName), nid, DoseAlert(r.id, at, nid))
    }

    internal companion object { const val ALERT_ACTOR = "notification" }
}

internal fun MedicationReminderEntity.toModel(medicineName: String) = MedicationReminder(
    id = id,
    medicationId = patientMedicationId,
    medicine = medicineName,
    times = ReminderSchedule.parse(times),
    active = active,
    scheduleType = runCatching { MedicationScheduleType.valueOf(scheduleType) }.getOrDefault(MedicationScheduleType.DAILY),
    daysOfWeek = ReminderSchedule.parseDays(daysOfWeek),
    intervalDays = intervalDays,
    anchorDate = anchorDate?.let(LocalDate::ofEpochDay),
    mealRelation = runCatching { MealRelation.valueOf(mealRelation) }.getOrDefault(MealRelation.NONE),
    medForm = runCatching { MedForm.valueOf(medForm) }.getOrDefault(MedForm.PILL),
    doseLabel = doseLabel,
    snoozeMinutes = snoozeMinutes,
)

internal data class DoseAlert(val reminderId: String, val at: Long, val notificationId: Int)

/** Posts patient alerts. Names stay off the lock screen (private visibility with a generic public version). */
internal object PatientAlerts {
    const val CHANNEL = "patient_alerts"


    private fun doseAction(ctx: Context, d: DoseAlert, outcome: DoseOutcome, label: Int): NotificationCompat.Action {
        val i = Intent(ctx, DoseActionReceiver::class.java).setAction("com.medinest.DOSE_${outcome.name}")
            .putExtra("id", d.reminderId).putExtra("at", d.at).putExtra("nid", d.notificationId).putExtra("outcome", outcome.name)
        val pi = PendingIntent.getBroadcast(ctx, (d.notificationId * 31) + outcome.ordinal, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Action.Builder(0, ctx.getString(label), pi).build()
    }

    /** [dose]: for a medicine reminder, adds Taken / Snooze / Skip buttons for exactly that dose. */
    fun post(ctx: Context, patientId: String, title: String, text: String, id: Int, dose: DoseAlert? = null) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_patient_alerts), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).putExtra(DeepLinks.EXTRA_PATIENT, patientId).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle(ctx.getString(R.string.alert_public)).build()
        val b = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title).setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setContentIntent(open).setAutoCancel(true).setGroup("patient-$patientId")
        dose?.let { d ->
            b.addAction(doseAction(ctx, d, DoseOutcome.TAKEN, R.string.dose_action_taken))
            b.addAction(doseAction(ctx, d, DoseOutcome.SNOOZED, R.string.dose_action_snooze))
            b.addAction(doseAction(ctx, d, DoseOutcome.SKIPPED, R.string.dose_action_skip))
        }
        val n = b.build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

/** Patient to open after a notification tap; the shell navigates once someone is signed in. */
object DeepLinks {
    const val EXTRA_PATIENT = "open_patient"
    const val EXTRA_APPOINTMENT = "open_appointment"
    val pendingPatient = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val pendingAppointment = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

@HiltWorker
class MedicationReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repo: ActivityRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        val isSnooze = inputData.getBoolean("snoozed", false)
        repo.medicationAlert(id, inputData.getLong("at", 0), isSnooze) { pid, t, x, n, d -> PatientAlerts.post(applicationContext, pid, t, x, n, d) }
        if (!isSnooze) repo.scheduleNext(id)
        return Result.success()
    }
}

@HiltWorker
class ActivityWatcherWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repo: ActivityRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        repo.sweep { pid, t, x, n -> PatientAlerts.post(applicationContext, pid, t, x, n) }
        MedicineWidget.refresh(applicationContext)
        return Result.success()
    }
}

/** Handles Taken / Skip / Snooze pressed on a medicine reminder, then clears the notification. */
@dagger.hilt.android.AndroidEntryPoint
class DoseActionReceiver : android.content.BroadcastReceiver() {
    @javax.inject.Inject lateinit var repo: ActivityRepository

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val at = intent.getLongExtra("at", 0)
        val outcome = runCatching { DoseOutcome.valueOf(intent.getStringExtra("outcome").orEmpty()) }.getOrNull() ?: return
        val nid = intent.getIntExtra("nid", 0)
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                repo.recordFromAlert(id, at, outcome)
                NotificationManagerCompat.from(context).cancel(nid)
            } finally { pending.finish() }
        }
    }
}

/**
 * Home-screen widget: today's medicines done out of due, the next dose, and Taken / Quick log buttons.
 * Taken goes through [DoseActionReceiver], the same path as the notification button.
 */
@dagger.hilt.android.AndroidEntryPoint
class MedicineWidget : android.appwidget.AppWidgetProvider() {
    @javax.inject.Inject lateinit var repo: ActivityRepository

    data class Dose(val reminderId: String, val at: Long, val firstName: String, val medicine: String, val done: Boolean)
    data class Today(val done: Int, val total: Int, val next: Dose?)

    override fun onUpdate(context: Context, manager: android.appwidget.AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val today = runCatching { repo.widgetToday() }.getOrNull()
                ids.forEach { manager.updateAppWidget(it, views(context, today)) }
            } finally { pending.finish() }
        }
    }

    companion object {
        /** Redraws every placed widget (after a dose is recorded, and with the 15-minute background check). */
        fun refresh(context: Context) {
            val m = android.appwidget.AppWidgetManager.getInstance(context) ?: return
            val ids = m.getAppWidgetIds(android.content.ComponentName(context, MedicineWidget::class.java))
            if (ids.isEmpty()) return
            context.sendBroadcast(Intent(context, MedicineWidget::class.java)
                .setAction(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }

        private fun views(ctx: Context, t: Today?): android.widget.RemoteViews {
            val v = android.widget.RemoteViews(ctx.packageName, R.layout.widget_today)
            val openApp = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.widget_root, openApp)
            val quickLog = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_QUICK_LOG, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.widget_quick_log, quickLog)
            if (t == null || t.total == 0) {
                v.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_title))
                v.setTextViewText(R.id.widget_next, ctx.getString(R.string.widget_none))
                v.setViewVisibility(R.id.widget_taken, android.view.View.GONE)
                return v
            }
            v.setTextViewText(R.id.widget_title, ctx.getString(R.string.widget_progress, t.done, t.total))
            val next = t.next
            if (next == null) {
                v.setTextViewText(R.id.widget_next, ctx.getString(R.string.widget_all_done))
                v.setViewVisibility(R.id.widget_taken, android.view.View.GONE)
            } else {
                val time = java.time.format.DateTimeFormatter.ofPattern("h:mm a").withZone(java.time.ZoneId.systemDefault()).format(Instant.ofEpochMilli(next.at))
                v.setTextViewText(R.id.widget_next, ctx.getString(R.string.widget_next, time, next.firstName, next.medicine))
                v.setViewVisibility(R.id.widget_taken, android.view.View.VISIBLE)
                val nid = (next.reminderId + next.at).hashCode()
                val taken = Intent(ctx, DoseActionReceiver::class.java).setAction("com.medinest.WIDGET_TAKEN")
                    .putExtra("id", next.reminderId).putExtra("at", next.at).putExtra("nid", nid).putExtra("outcome", DoseOutcome.TAKEN.name)
                v.setOnClickPendingIntent(R.id.widget_taken, PendingIntent.getBroadcast(ctx, 2, taken, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            return v
        }

        const val EXTRA_QUICK_LOG = "open_quick_log"
    }
}
