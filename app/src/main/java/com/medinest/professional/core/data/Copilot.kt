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
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.medinest.professional.MainActivity
import com.medinest.professional.R
import com.medinest.professional.core.database.dao.AiDao
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AnalysisKind
import com.medinest.professional.core.model.DateRange
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.security.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AI Copilot settings. Off by default. [actorId] is the administrator who switched it on: background work runs with
 * that person's permissions and every AI request is audited under their name.
 */
data class CopilotSettings(
    val autoAnalyze: Boolean = false,
    val dailyReport: Boolean = false,
    val dailyHour: Int = 8,
    val actorId: String? = null,
    val enabledAt: Long = 0,
)

data class CopilotStatus(val settings: CopilotSettings, val analyzed24h: Int, val draftsPending: Int)

data class DailyDigest(val appointmentsToday: Int, val analyzed24h: Int, val draftsPending: Int, val activePatients: Int, val patientReports: Int)

/** Notification text: counts only, never names, so nothing identifying shows even when the phone is unlocked. */
object DailyDigestText {
    fun summary(d: DailyDigest): String = listOf(
        plural(d.appointmentsToday, "appointment", "appointments") + " today",
        plural(d.analyzed24h, "report analyzed", "reports analyzed"),
        plural(d.draftsPending, "AI draft to review", "AI drafts to review"),
    ).joinToString(" · ")

    fun details(d: DailyDigest): String = summary(d) + "\n" +
        if (d.activePatients == 0) "No new results or visits were recorded yesterday."
        else plural(d.activePatients, "patient", "patients") + " had new results or visits yesterday" +
            if (d.patientReports > 0) "; " + plural(d.patientReports, "daily report was", "daily reports were") + " drafted for review." else "."

    private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
}

interface CopilotSettingsSource {
    val settings: Flow<CopilotSettings>
    suspend fun save(value: CopilotSettings)
}

@Singleton
class DataStoreCopilotSettings @Inject constructor(private val dataStore: DataStore<Preferences>) : CopilotSettingsSource {
    override val settings: Flow<CopilotSettings> = dataStore.data.map {
        CopilotSettings(it[AUTO] == true, it[DAILY] == true, it[HOUR] ?: 8, it[ACTOR], it[SINCE] ?: 0)
    }
    override suspend fun save(value: CopilotSettings) {
        dataStore.edit {
            it[AUTO] = value.autoAnalyze; it[DAILY] = value.dailyReport; it[HOUR] = value.dailyHour; it[SINCE] = value.enabledAt
            if (value.actorId != null) it[ACTOR] = value.actorId else it.remove(ACTOR)
        }
    }

    private companion object {
        val AUTO = booleanPreferencesKey("copilot_auto")
        val DAILY = booleanPreferencesKey("copilot_daily")
        val HOUR = intPreferencesKey("copilot_hour")
        val ACTOR = stringPreferencesKey("copilot_actor")
        val SINCE = longPreferencesKey("copilot_since")
    }
}

interface CopilotScheduler {
    /** Analyze new reports soon (when online). */
    fun kick()
    fun scheduleDaily(hour: Int)
    fun cancelDaily()
}

class WorkManagerCopilotScheduler @Inject constructor(@ApplicationContext private val context: Context, private val clock: Clock) : CopilotScheduler {
    override fun kick() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            // Append: a document added while a sweep runs is picked up by the next one instead of being dropped.
            // No network requirement: on-device AI works offline; cloud providers that can't connect ask for a retry.
            "copilot-sweep", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<CopilotSweepWorker>()
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build(),
        )
    }

    override fun scheduleDaily(hour: Int) {
        val now = ZonedDateTime.now(clock.withZone(ZoneId.systemDefault()))
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "copilot-daily", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DailyReportWorker>(24, TimeUnit.HOURS).setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS).build(),
        )
    }

    override fun cancelDaily() { WorkManager.getInstance(context).cancelUniqueWork("copilot-daily") }
}

@Singleton
class CopilotRepository @Inject constructor(
    private val source: CopilotSettingsSource,
    private val scheduler: CopilotScheduler,
    private val ai: AiRepository,
    private val dao: AiDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    val settings: Flow<CopilotSettings> get() = source.settings

    fun observeStatus(): Flow<CopilotStatus> {
        val since = clock.millis() - DAY_MS
        return combine(source.settings, dao.observeAutoCount(since, AnalysisKind.AUTOMATIC), dao.observePendingCount()) { s, n, p -> CopilotStatus(s, n, p) }
    }

    /** Only an administrator who may also use AI can switch the copilot on; they become its actor. */
    suspend fun save(autoAnalyze: Boolean, dailyReport: Boolean, hour: Int) {
        val s = sessions.require(Permission.CONFIGURE_AI)
        if ((autoAnalyze || dailyReport) && !s.has(Permission.USE_AI)) throw ValidationException("copilot", "Turn this on from an account that can use the AI assistant")
        if (hour !in 0..23) throw ValidationException("hour", "Choose an hour between 0 and 23")
        val old = source.settings.first()
        val on = autoAnalyze || dailyReport
        source.save(CopilotSettings(autoAnalyze, dailyReport, hour, if (on) s.staffId else null, if (on && old.enabledAt == 0L) clock.millis() else if (on) old.enabledAt else 0))
        if (dailyReport) scheduler.scheduleDaily(hour) else scheduler.cancelDaily()
        if (autoAnalyze) scheduler.kick()
        audit.log(s.staffId, if (on) "COPILOT_ENABLED" else "COPILOT_DISABLED", "clinic", s.clinicId)
    }

    fun kick() = scheduler.kick()

    /** What a sweep did: summaries written, and whether a cloud provider was unreachable (retry later). */
    data class SweepResult(val written: Int, val retryNeeded: Boolean)

    /** Analyzes verified lab reports and OCR-complete documents that have no AI summary yet. Returns the number written. */
    suspend fun sweep(limit: Int = 10): Int = sweepWithStatus(limit).written

    /** Like [sweep], with the retry signal returned to the caller, so two jobs never share it. */
    suspend fun sweepWithStatus(limit: Int = 10): SweepResult {
        val st = source.settings.first()
        if (!st.autoAnalyze) return SweepResult(0, false)
        val actor = ai.copilotActor(st.actorId) ?: return SweepResult(0, false)
        val since = maxOf(st.enabledAt, clock.millis() - 7 * DAY_MS)
        var done = 0
        var retryNeeded = false
        try {
            // Acting as the administrator who turned it on, so their provider (own key or on-device model) is used.
            sessions.actingAs(actor) {
                for (id in dao.labReportsAwaitingAi(since, limit)) if (runCatchingSkip { ai.autoExplainLabReport(id, actor) } != null) done++
                for (id in dao.documentsAwaitingAi(since, limit)) if (runCatchingSkip { ai.autoSummarizeDocument(id, actor) } != null) done++
            }
        } catch (e: AiError) {
            // AI turned off or not configured: stop quietly. No connection: ask WorkManager to retry later.
            retryNeeded = e is AiError.Network
        }
        return SweepResult(done, retryNeeded)
    }

    /** One item failing (access removed, record changed) must not stop the rest; AI-wide errors are rethrown. */
    private inline fun runCatchingSkip(block: () -> String?): String? = try { block() } catch (e: AiError) {
        if (e is AiError.ConsentRequired) null else throw e
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    /** Morning digest. Counts come from the database; patient reports are AI drafts that need clinician approval. */
    suspend fun daily(maxPatients: Int = 10): DailyDigest {
        val st = source.settings.first()
        val now = clock.millis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(clock.withZone(zone))
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        sweep()
        val active = dao.patientsWithActivity(now - DAY_MS, maxPatients)
        var reports = 0
        val actor = ai.copilotActor(st.actorId)
        if (st.dailyReport && actor != null) {
            val day = DateRange(today.minusDays(1), today)
            try {
                sessions.actingAs(actor) {
                    for (pid in active) if (runCatchingSkip { ai.dailyPatientReport(pid, actor, day) } != null) reports++
                }
            } catch (e: AiError) { /* offline or disabled: digest still goes out */ }
        }
        return DailyDigest(
            dao.scheduledBetween(start, today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()),
            dao.autoCount(now - DAY_MS, AnalysisKind.AUTOMATIC), dao.pendingCount(), active.size, reports,
        )
    }

    companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}

@HiltWorker
class CopilotSweepWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val copilot: CopilotRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val r = copilot.sweepWithStatus()
        return if (r.retryNeeded && runAttemptCount < 4) Result.retry() else Result.success()
    }
}

@HiltWorker
class DailyReportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val copilot: CopilotRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!copilot.settings.first().dailyReport) return Result.success()
        val d = copilot.daily()
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.channel_daily_report), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val public = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(ctx.getString(R.string.daily_report_public)).build()
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(ctx.getString(R.string.daily_report_title))
            .setContentText(DailyDigestText.summary(d))
            .setStyle(NotificationCompat.BigTextStyle().bigText(DailyDigestText.details(d)))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, n)
        return Result.success()
    }

    companion object {
        const val CHANNEL = "daily_report"
        const val NOTIFICATION_ID = 7001
    }
}
