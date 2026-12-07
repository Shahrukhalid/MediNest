package com.medinest.professional.core.data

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
import com.medinest.professional.core.model.AlertPrefs
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.MedicationReminder
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ReminderSchedule
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Patient activity feed, medication reminders and per-patient alerts (Phase I). */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ActivityRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: ActivityDao,
    private val patients: PatientDao,
    private val meds: MedicationDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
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
        ActivityKind.CONSULT, ActivityKind.AI -> s.has(Permission.VIEW_CLINICAL_NOTES)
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
            val names = list.take(50).associate { it.patient.id to it.patient.fullName }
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
            rs.mapNotNull { r -> names[r.patientMedicationId]?.let { MedicationReminder(r.id, r.patientMedicationId, it, ReminderSchedule.parse(r.times), r.active) } }
        })
    }

    /** Today's doses with what was recorded for each. */
    fun today(patientId: String): Flow<List<DoseSlot>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val day = LocalDate.now(clock)
        val from = day.atStartOfDay(zone()).toInstant().toEpochMilli()
        emitAll(combine(reminders(patientId), dao.observeDoses(patientId, from)) { rs, logs ->
            rs.filter { it.active }.flatMap { r ->
                ReminderSchedule.slots(r.times, day, zone()).map { at ->
                    DoseSlot(r.id, r.medicationId, r.medicine, at, logs.firstOrNull { it.reminderId == r.id && it.scheduledAt == at.toEpochMilli() }?.outcome)
                }
            }.sortedBy { it.at }
        })
    }

    /** Sets (or clears, with an empty list) the daily reminder times for one current medicine. */
    suspend fun setReminder(patientId: String, medicationId: String, times: List<LocalTime>) {
        val s = requirePatient(patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        if (times.size > 8) throw ValidationException("times", "At most 8 times a day")
        val existing = dao.observeReminders(patientId).first().firstOrNull { it.patientMedicationId == medicationId }
        val r = MedicationReminderEntity(existing?.id ?: UUID.randomUUID().toString(), patientId, medicationId, ReminderSchedule.format(times),
            times.isNotEmpty(), existing?.createdAt ?: clock.millis(), existing?.createdBy ?: s.staffId)
        dao.upsertReminder(r)
        if (dao.prefs(patientId) == null) savePrefsInternal(patientId, AlertPrefs())
        audit.log(s.staffId, if (times.isEmpty()) "MED_REMINDER_OFF" else "MED_REMINDER_SET", "patient", patientId)
        schedule(r)
    }

    /** Records a dose as given or skipped. Only signed-in staff can do this (never from a notification action). */
    suspend fun recordDose(slot: DoseSlot, patientId: String, given: Boolean) {
        val s = requirePatient(patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        if (dao.doseCount(slot.reminderId, slot.at.toEpochMilli()) > 0) throw ConflictException("This dose is already recorded")
        if (slot.at.isAfter(clock.instant().plusSeconds(3600))) throw ValidationException("time", "This dose is not due yet")
        dao.insertDose(MedicationDoseLogEntity(UUID.randomUUID().toString(), patientId, slot.reminderId, slot.medicationId, slot.at.toEpochMilli(),
            if (given) "GIVEN" else "SKIPPED", clock.millis(), s.staffId))
        audit.log(s.staffId, if (given) "DOSE_GIVEN" else "DOSE_SKIPPED", "patient", patientId)
    }

    private fun schedule(r: MedicationReminderEntity) {
        val wm = WorkManager.getInstance(context)
        val name = "med-reminder-${r.id}"
        val next = if (r.active) ReminderSchedule.next(ReminderSchedule.parse(r.times), clock.instant(), zone()) else null
        if (next == null) { wm.cancelUniqueWork(name); return }
        wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<MedicationReminderWorker>()
            .setInitialDelay(next.toEpochMilli() - clock.millis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("id" to r.id, "at" to next.toEpochMilli())).build())
    }

    internal suspend fun rescheduleAll() = dao.activeReminders().forEach { schedule(it) }
    internal suspend fun reminderInternal(id: String) = dao.reminder(id)
    internal suspend fun scheduleNext(id: String) { dao.reminder(id)?.let { schedule(it) } }

    // ---------- Alerts ----------

    fun prefs(patientId: String): Flow<AlertPrefs?> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(dao.observePrefs(patientId).map { it?.let { p -> AlertPrefs(p.muted, p.medications, p.reports, p.feedIntervalMin) } })
    }

    suspend fun savePrefs(patientId: String, p: AlertPrefs) {
        val s = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        if (p.feedIntervalMin != null && p.feedIntervalMin !in 30..720) throw ValidationException("feed", "Choose between 30 minutes and 12 hours")
        savePrefsInternal(patientId, p)
        audit.log(s.staffId, "PATIENT_ALERTS_UPDATED", "patient", patientId)
    }

    private suspend fun savePrefsInternal(patientId: String, p: AlertPrefs) {
        val old = dao.prefs(patientId)
        dao.upsertPrefs(PatientAlertPrefsEntity(patientId, p.muted, p.medications, p.reports, p.feedIntervalMin,
            old?.reportsSeenAt ?: clock.millis(), old?.feedAlertedFor, clock.millis()))
        ensureWatcher()
    }

    fun ensureWatcher() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("activity-watcher", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ActivityWatcherWorker>(15, TimeUnit.MINUTES).build())
    }

    /** Background check: new reports and overdue feeds for patients with alerts on. Updates its own bookmarks. */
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
            if (updated != p) dao.upsertPrefs(updated)
        }
    }

    internal suspend fun medicationAlert(id: String, at: Long, notify: (patientId: String, title: String, text: String, id: Int) -> Unit) {
        val r = dao.reminder(id)?.takeIf { it.active } ?: return
        val prefs = dao.prefs(r.patientId)
        if (prefs != null && (prefs.muted || !prefs.medications)) return
        if (dao.doseCount(r.id, at) > 0) return
        val patient = patients.getById(r.patientId) ?: return
        val med = meds.activeMedications(r.patientId).firstOrNull { it.id == r.patientMedicationId } ?: return
        notify(r.patientId, context.getString(R.string.alert_dose_title, patient.fullName), context.getString(R.string.alert_dose_text, med.medicineName), (r.id + at).hashCode())
    }
}

/** Posts patient alerts. Names stay off the lock screen (private visibility with a generic public version). */
internal object PatientAlerts {
    const val CHANNEL = "patient_alerts"

    fun post(ctx: Context, patientId: String, title: String, text: String, id: Int) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_patient_alerts), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, id, Intent(ctx, MainActivity::class.java).putExtra(DeepLinks.EXTRA_PATIENT, patientId).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground).setContentTitle(ctx.getString(R.string.alert_public)).build()
        val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title).setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setContentIntent(open).setAutoCancel(true).setGroup("patient-$patientId").build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

/** Patient to open after a notification tap; the shell navigates once someone is signed in. */
object DeepLinks {
    const val EXTRA_PATIENT = "open_patient"
    val pendingPatient = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}

@HiltWorker
class MedicationReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repo: ActivityRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        repo.medicationAlert(id, inputData.getLong("at", 0)) { pid, t, x, n -> PatientAlerts.post(applicationContext, pid, t, x, n) }
        repo.scheduleNext(id)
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
        return Result.success()
    }
}
