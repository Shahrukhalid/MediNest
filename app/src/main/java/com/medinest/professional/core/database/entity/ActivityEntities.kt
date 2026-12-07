package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Recurring reminder schedule for one of a patient's current medicines. */
@Entity(tableName = "medication_reminders", indices = [Index("patient_id"), Index("patient_medication_id")])
data class MedicationReminderEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "patient_medication_id") val patientMedicationId: String,
    val times: String,
    val active: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "schedule_type", defaultValue = "'DAILY'") val scheduleType: String = "DAILY",
    @ColumnInfo(name = "days_of_week") val daysOfWeek: String? = null,
    @ColumnInfo(name = "interval_days") val intervalDays: Int? = null,
    @ColumnInfo(name = "anchor_date") val anchorDate: Long? = null,
    @ColumnInfo(name = "meal_relation", defaultValue = "'NONE'") val mealRelation: String = "NONE",
    @ColumnInfo(name = "med_form", defaultValue = "'PILL'") val medForm: String = "PILL",
    @ColumnInfo(name = "dose_label") val doseLabel: String? = null,
    @ColumnInfo(name = "snooze_minutes", defaultValue = "15") val snoozeMinutes: Int = 15,
)

/** A scheduled dose marked as taken/given, skipped, or snoozed. */
@Entity(tableName = "medication_dose_logs", indices = [Index("patient_id"), Index("reminder_id", "scheduled_at")])
data class MedicationDoseLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "reminder_id") val reminderId: String,
    @ColumnInfo(name = "patient_medication_id") val patientMedicationId: String,
    @ColumnInfo(name = "scheduled_at") val scheduledAt: Long,
    val outcome: String,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
    @ColumnInfo(name = "snoozed_until") val snoozedUntil: Long? = null,
    val notes: String? = null,
    @ColumnInfo(name = "recorded_source", defaultValue = "'CLINICIAN'") val recordedSource: String = "CLINICIAN",
)

/** Which updates about a patient this device notifies about. A row exists only once someone turned alerts on. */
@Entity(tableName = "patient_alert_prefs")
data class PatientAlertPrefsEntity(
    @PrimaryKey @ColumnInfo(name = "patient_id") val patientId: String,
    val muted: Boolean,
    val medications: Boolean,
    val reports: Boolean,
    @ColumnInfo(name = "feed_interval_min") val feedIntervalMin: Int?,
    @ColumnInfo(name = "reports_seen_at") val reportsSeenAt: Long,
    @ColumnInfo(name = "feed_alerted_for") val feedAlertedFor: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "refill_alerts", defaultValue = "1") val refillAlerts: Boolean = true,
    @ColumnInfo(name = "feeding_reminder_times") val feedingReminderTimes: String? = null,
)

/** One line of the activity feed, built from the record tables by [com.medinest.professional.core.database.dao.ActivityDao]. */
data class ActivityRow(
    val kind: String,
    @ColumnInfo(name = "ref_id") val refId: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val title: String,
    val detail: String?,
    val at: Long,
)
