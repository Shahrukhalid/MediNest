package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

private const val P = "patient_id"

@Entity(
    tableName = "feeding_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "fed_at")],
)
data class FeedingLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "fed_at") val fedAt: Long,
    @ColumnInfo(name = "feed_type") val feedType: String,
    val side: String?,
    @ColumnInfo(name = "duration_min") val durationMin: Int?,
    @ColumnInfo(name = "quantity_ml") val quantityMl: Double?,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
    @ColumnInfo(name = "food_item") val foodItem: String? = null,
    @ColumnInfo(name = "quantity_unit") val quantityUnit: String? = null,
    @ColumnInfo(name = "recorded_source", defaultValue = "'CLINICIAN'") val recordedSource: String = "CLINICIAN",
)

@Entity(
    tableName = "sleep_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "start_at")],
)
data class SleepLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "start_at") val startAt: Long,
    @ColumnInfo(name = "end_at") val endAt: Long,
    @ColumnInfo(name = "sleep_kind") val sleepKind: String,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
    @ColumnInfo(name = "wake_count") val wakeCount: Int? = null,
    val quality: String? = null,
    @ColumnInfo(name = "recorded_source", defaultValue = "'CLINICIAN'") val recordedSource: String = "CLINICIAN",
)

@Entity(
    tableName = "growth_measurements",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "measured_on")],
)
data class GrowthMeasurementEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "measured_on") val measuredOn: Long,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    @ColumnInfo(name = "length_cm") val lengthCm: Double?,
    @ColumnInfo(name = "length_method") val lengthMethod: String?,
    @ColumnInfo(name = "head_circumference_cm") val headCircumferenceCm: Double?,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "digestion_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "occurred_at")],
)
data class DigestionLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "event_kind") val eventKind: String,
    @ColumnInfo(name = "stool_consistency") val stoolConsistency: String?,
    @ColumnInfo(name = "stool_color") val stoolColor: String?,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

/** Recorded vaccinations and planned doses. No national schedule is assumed; clinics enter their own. */
@Entity(
    tableName = "vaccinations",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P), Index("due_on")],
)
data class VaccinationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "vaccine_name") val vaccineName: String,
    @ColumnInfo(name = "dose_label") val doseLabel: String?,
    val status: String,
    @ColumnInfo(name = "given_on") val givenOn: Long?,
    @ColumnInfo(name = "due_on") val dueOn: Long?,
    @ColumnInfo(name = "lot_number") val lotNumber: String?,
    val site: String?,
    val notes: String?,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "developmental_milestones",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P)],
)
data class MilestoneEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    val domain: String,
    val description: String,
    @ColumnInfo(name = "achieved_on") val achievedOn: Long?,
    val notes: String?,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

data class GrowthRow(@Embedded val g: GrowthMeasurementEntity, @ColumnInfo(name = "by_name") val byName: String?)
