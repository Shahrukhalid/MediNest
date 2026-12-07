package com.medinest.professional.core.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.medinest.professional.MainActivity
import com.medinest.professional.R
import com.medinest.professional.core.database.dao.AppointmentDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.AppointmentEntity
import com.medinest.professional.core.database.entity.AppointmentRow
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Appointment
import com.medinest.professional.core.model.AppointmentDraft
import com.medinest.professional.core.model.AppointmentStatus
import com.medinest.professional.core.model.AppointmentType
import com.medinest.professional.core.model.BookingResult
import com.medinest.professional.core.model.CalendarMath
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Schedules local reminder notifications; replaced by a fake in tests. */
interface ReminderScheduler {
    fun schedule(appointmentId: String, fireAt: Instant)
    fun cancel(appointmentId: String)
}

class WorkManagerReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) : ReminderScheduler {
    override fun schedule(appointmentId: String, fireAt: Instant) {
        val delay = Duration.between(clock.instant(), fireAt).toMillis().coerceAtLeast(0)
        WorkManager.getInstance(context).enqueueUniqueWork(
            "reminder-$appointmentId", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("appointmentId" to appointmentId)).build(),
        )
    }

    override fun cancel(appointmentId: String) {
        WorkManager.getInstance(context).cancelUniqueWork("reminder-$appointmentId")
    }
}

/**
 * Posts the reminder if the appointment is still scheduled. The lock-screen version hides the patient's name.
 * Works fully offline.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: AppointmentDao,
    private val clock: Clock,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("appointmentId") ?: return Result.failure()
        val a = dao.get(id) ?: return Result.success()
        if (a.status != AppointmentStatus.SCHEDULED.name || a.startUtc < clock.millis() - 60_000) return Result.success()
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Result.success()
        }
        Reminders.ensureChannel(ctx)
        val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of(a.zoneId)).format(Instant.ofEpochMilli(a.startUtc))
        val open = PendingIntent.getActivity(
            ctx, id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(DeepLinks.EXTRA_APPOINTMENT, a.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(ctx, Reminders.CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(ctx.getString(R.string.reminder_public_title)).setContentText(time).build()
        val n = NotificationCompat.Builder(ctx, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("${a.title} · $time")
            .setContentText(ctx.getString(R.string.reminder_body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id.hashCode(), n)
        return Result.success()
    }
}

object Reminders {
    const val CHANNEL = "appointments"
    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_appointments), NotificationManager.IMPORTANCE_DEFAULT))
        }
    }
}

/**
 * Re-enqueues reminders after the device clock or timezone changes. Appointment instants never change, but
 * WorkManager delays are relative, so they are recomputed from the stored instants.
 */
@AndroidEntryPoint
class TimeChangeReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: AppointmentDao
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var activity: ActivityRepository
    @Inject lateinit var clock: Clock

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val now = clock.instant()
                dao.upcomingWithReminders(now.toEpochMilli()).forEach { a ->
                    val fireAt = Instant.ofEpochMilli(a.startUtc).minus(Duration.ofMinutes((a.reminderMinutes ?: 0).toLong()))
                    if (fireAt.isAfter(now.minusSeconds(60))) scheduler.schedule(a.id, fireAt)
                }
                activity.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}

@Singleton
class AppointmentRepository @Inject constructor(
    private val dao: AppointmentDao,
    private val patients: PatientDao,
    private val clinics: ClinicDao,
    private val reminders: ReminderScheduler,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private fun viewer(): Session = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)

    suspend fun clinicZone(): ZoneId {
        val s = viewer()
        return clinics.getById(s.clinicId)?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    }

    fun observeRange(from: Instant, to: Instant): Flow<List<Appointment>> {
        val s = viewer()
        return dao.observeRange(s.clinicId, from.toEpochMilli(), to.toEpochMilli(), restrictedStaffId(s), s.staffId).map { l -> l.map { it.toModel() } }
    }

    fun observeForPatient(patientId: String): Flow<List<Appointment>> {
        val s = viewer()
        return dao.observeForPatient(s.clinicId, patientId, restrictedStaffId(s), s.staffId).map { l -> l.map { it.toModel() } }
    }

    private suspend fun canAccess(s: Session, a: AppointmentEntity): Boolean {
        if (a.clinicId != s.clinicId) return false
        val pid = a.patientId
        if (pid != null) {
            val p = patients.getById(pid) ?: return false
            return patients.canOpen(s, p) || a.practitionerStaffId == s.staffId
        }
        return a.createdBy == s.staffId || a.practitionerStaffId == s.staffId
    }

    fun observe(id: String): Flow<Appointment?> = dao.observe(id).map { row ->
        val s = viewer()
        row?.takeIf { canAccess(s, it.a) }?.toModel()
    }

    /**
     * Creates or reschedules an appointment (or a recurring series on new booking). Overlaps with the practitioner's
     * other scheduled appointments are returned for confirmation unless [allowOverlap]; nothing is saved until then.
     */
    suspend fun save(existingId: String?, d: AppointmentDraft, allowOverlap: Boolean): BookingResult {
        val s = sessions.require(Permission.MANAGE_APPOINTMENTS)
        val zone = clinicZone()
        if (d.type.needsPatient && d.patientId == null) throw ValidationException("patient", "Choose a patient")
        d.patientId?.let { pid ->
            val p = patients.getById(pid) ?: throw ConflictException("Patient not found")
            if (p.isArchived) throw ConflictException("Patient is archived")
            if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.MANAGE_APPOINTMENTS)
        }
        if (d.durationMinutes !in 5..720) throw ValidationException("duration", "Duration must be 5 minutes to 12 hours")
        if (d.reminderMinutes != null && d.reminderMinutes !in 0..10_080) throw ValidationException("reminder", "Reminder up to 7 days before")
        val count = if (existingId == null && d.recurrence != com.medinest.professional.core.model.AppointmentRecurrence.NONE) {
            d.recurrenceCount.coerceIn(2, 24)
        } else 1
        val title = Validators.requireName("title", d.title.ifBlank { d.type.label })
        val existing = existingId?.let { dao.get(it)?.takeIf { e -> e.clinicId == s.clinicId } ?: throw ConflictException("Appointment not found") }
        if (existing != null) {
            if (!canAccess(s, existing)) throw AccessDeniedException(Permission.MANAGE_APPOINTMENTS)
            if (existing.status != AppointmentStatus.SCHEDULED.name) throw ConflictException("Only scheduled appointments can be changed")
        }

        val dates = (0 until count).map { idx ->
            when (d.recurrence) {
                com.medinest.professional.core.model.AppointmentRecurrence.NONE -> d.date
                com.medinest.professional.core.model.AppointmentRecurrence.DAILY -> d.date.plusDays(idx.toLong())
                com.medinest.professional.core.model.AppointmentRecurrence.WEEKLY -> d.date.plusWeeks(idx.toLong())
                com.medinest.professional.core.model.AppointmentRecurrence.BIWEEKLY -> d.date.plusWeeks(idx * 2L)
                com.medinest.professional.core.model.AppointmentRecurrence.MONTHLY -> d.date.plusMonths(idx.toLong())
            }
        }
        val windows = dates.map { dt ->
            val st = CalendarMath.toInstant(dt, d.startTime, zone)
            st to st.plus(Duration.ofMinutes(d.durationMinutes.toLong()))
        }
        if (!allowOverlap && d.practitionerId != null) {
            val clashes = windows.flatMap { (st, en) ->
                dao.overlapping(s.clinicId, d.practitionerId, st.toEpochMilli(), en.toEpochMilli(), existingId ?: "")
            }.distinctBy { it.a.id }
            if (clashes.isNotEmpty()) return BookingResult.Conflicts(clashes.map { it.toModel() })
        }
        val now = clock.millis()
        val seriesId = if (count > 1) UUID.randomUUID().toString() else existing?.seriesId
        val ruleName = if (count > 1) d.recurrence.name else existing?.recurrenceRule
        val recurrenceEnd = if (count > 1) windows.last().second.toEpochMilli() else existing?.recurrenceEndUtc
        val notesClean = Validators.optionalText(d.notes, 500)
        val entities = windows.mapIndexed { idx, (st, en) ->
            val id = if (idx == 0) existingId ?: UUID.randomUUID().toString() else UUID.randomUUID().toString()
            AppointmentEntity(
                id, s.clinicId, d.patientId, d.practitionerId, d.type.name, title,
                st.toEpochMilli(), en.toEpochMilli(), zone.id, AppointmentStatus.SCHEDULED.name,
                d.reminderMinutes, notesClean, null,
                if (idx == 0) existing?.createdAt ?: now else now,
                if (idx == 0) existing?.createdBy ?: s.staffId else s.staffId,
                now, s.staffId,
                seriesId = seriesId, recurrenceRule = ruleName, recurrenceEndUtc = recurrenceEnd,
            )
        }
        tx.run {
            entities.forEachIndexed { idx, entity ->
                if (idx == 0 && existing != null) dao.update(entity) else dao.insert(entity)
            }
            audit.log(
                s.staffId,
                if (existing != null) "APPOINTMENT_RESCHEDULED" else if (count > 1) "APPOINTMENT_SERIES_BOOKED" else "APPOINTMENT_BOOKED",
                d.patientId?.let { "patient" } ?: "appointment",
                d.patientId ?: entities.first().id,
            )
        }
        entities.forEach(::syncReminder)
        return BookingResult.Saved(entities.first().id)
    }

    suspend fun cancelSeries(seriesId: String, reason: String) {
        val s = sessions.require(Permission.MANAGE_APPOINTMENTS)
        val why = Validators.requireName("reason", reason)
        val list = dao.scheduledInSeries(s.clinicId, seriesId).filter { canAccess(s, it) }
        if (list.isEmpty()) throw ConflictException("No scheduled appointments in series")
        val now = clock.millis()
        tx.run {
            list.forEach { a ->
                dao.update(a.copy(status = AppointmentStatus.CANCELLED.name, cancelReason = why, updatedAt = now, updatedBy = s.staffId))
            }
            val first = list.first()
            audit.log(s.staffId, "APPOINTMENT_SERIES_CANCELLED", first.patientId?.let { "patient" } ?: "appointment", first.patientId ?: seriesId)
        }
        list.forEach { reminders.cancel(it.id) }
    }

    suspend fun setStatus(id: String, status: AppointmentStatus, reason: String?) {
        val s = sessions.require(Permission.MANAGE_APPOINTMENTS)
        val a = dao.get(id)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Appointment not found")
        if (!canAccess(s, a)) throw AccessDeniedException(Permission.MANAGE_APPOINTMENTS)
        if (a.status != AppointmentStatus.SCHEDULED.name) throw ConflictException("This appointment is already ${a.status.lowercase()}")
        if (status == AppointmentStatus.SCHEDULED) throw ValidationException("status", "Invalid status")
        val why = if (status == AppointmentStatus.CANCELLED) Validators.requireName("reason", reason.orEmpty()) else null
        val updated = a.copy(status = status.name, cancelReason = why, updatedAt = clock.millis(), updatedBy = s.staffId)
        tx.run {
            dao.update(updated)
            audit.log(s.staffId, "APPOINTMENT_${status.name}", a.patientId?.let { "patient" } ?: "appointment", a.patientId ?: id)
        }
        syncReminder(updated)
    }

    private fun syncReminder(a: AppointmentEntity) {
        val fire = a.reminderMinutes?.let { Instant.ofEpochMilli(a.startUtc).minus(Duration.ofMinutes(it.toLong())) }
        if (a.status == AppointmentStatus.SCHEDULED.name && fire != null && Instant.ofEpochMilli(a.startUtc).isAfter(clock.instant())) {
            reminders.schedule(a.id, fire)
        } else {
            reminders.cancel(a.id)
        }
    }
}

private fun AppointmentRow.toModel() = Appointment(
    a.id, AppointmentType.valueOf(a.type), a.title, a.patientId, patientName, a.practitionerStaffId, practitionerName,
    Instant.ofEpochMilli(a.startUtc), Instant.ofEpochMilli(a.endUtc), ZoneId.of(a.zoneId), AppointmentStatus.valueOf(a.status),
    a.reminderMinutes, a.notes, a.cancelReason,
    a.seriesId,
    runCatching { a.recurrenceRule?.let { com.medinest.professional.core.model.AppointmentRecurrence.valueOf(it) } }.getOrNull()
        ?: com.medinest.professional.core.model.AppointmentRecurrence.NONE,
    a.recurrenceEndUtc?.let(Instant::ofEpochMilli),
)
