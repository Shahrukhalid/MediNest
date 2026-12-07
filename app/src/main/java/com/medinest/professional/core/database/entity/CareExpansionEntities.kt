package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

private const val P = "patient_id"

/** Active in-progress sleep timer so sleep_logs only stores completed intervals. */
@Entity(
    tableName = "active_sleep_timers",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
)
data class ActiveSleepTimerEntity(
    @PrimaryKey @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "sleep_kind") val sleepKind: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    val notes: String?,
    @ColumnInfo(name = "started_by") val startedBy: String?,
)

@Entity(
    tableName = "nutrition_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "logged_at")],
)
data class NutritionLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "logged_at") val loggedAt: Long,
    @ColumnInfo(name = "meal_type") val mealType: String,
    @ColumnInfo(name = "food_items") val foodItems: String,
    val portion: String?,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Int?,
    val notes: String?,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "dietary_restrictions",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "is_active")],
)
data class DietaryRestrictionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    val restriction: String,
    val category: String,
    val notes: String?,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "hydration_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "logged_at")],
)
data class HydrationLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "logged_at") val loggedAt: Long,
    @ColumnInfo(name = "fluid_type") val fluidType: String,
    @ColumnInfo(name = "amount_ml") val amountMl: Double,
    val notes: String?,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "symptom_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "occurred_at")],
)
data class SymptomLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "symptom_type") val symptomType: String,
    val severity: Int,
    @ColumnInfo(name = "severity_label") val severityLabel: String,
    @ColumnInfo(name = "duration_min") val durationMin: Int?,
    val status: String,
    val notes: String?,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "physical_activity_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "logged_at")],
)
data class PhysicalActivityLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "logged_at") val loggedAt: Long,
    val category: String,
    @ColumnInfo(name = "activity_name") val activityName: String,
    @ColumnInfo(name = "duration_min") val durationMin: Int,
    val intensity: String,
    @ColumnInfo(name = "mobility_aid") val mobilityAid: String?,
    @ColumnInfo(name = "pain_during") val painDuring: Boolean?,
    val notes: String?,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "maternal_health_records",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "recorded_date")],
)
data class MaternalHealthEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "recorded_date") val recordedDateEpochDay: Long,
    val phase: String,
    @ColumnInfo(name = "gestational_weeks") val gestationalWeeks: Int?,
    @ColumnInfo(name = "gestational_days") val gestationalDays: Int?,
    @ColumnInfo(name = "postpartum_days") val postpartumDays: Int?,
    @ColumnInfo(name = "fundal_height_cm") val fundalHeightCm: Double?,
    @ColumnInfo(name = "fetal_heart_rate_bpm") val fetalHeartRateBpm: Int?,
    @ColumnInfo(name = "fetal_movements") val fetalMovements: String?,
    @ColumnInfo(name = "bleeding_level") val bleedingLevel: String?,
    @ColumnInfo(name = "blood_pressure_note") val bloodPressureNote: String?,
    @ColumnInfo(name = "lactation_status") val lactationStatus: String?,
    @ColumnInfo(name = "incision_status") val incisionStatus: String?,
    val notes: String?,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "mental_wellness_logs",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "logged_at")],
)
data class MentalWellnessEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "logged_at") val loggedAt: Long,
    @ColumnInfo(name = "mood_score") val moodScore: Int,
    @ColumnInfo(name = "mood_label") val moodLabel: String,
    @ColumnInfo(name = "stress_level") val stressLevel: Int,
    @ColumnInfo(name = "sleep_quality_rating") val sleepQualityRating: Int?,
    val triggers: String?,
    @ColumnInfo(name = "coping_notes") val copingNotes: String?,
    @ColumnInfo(name = "journal_note") val journalNote: String?,
    @ColumnInfo(name = "is_private") val isPrivate: Boolean,
    @ColumnInfo(name = "recorded_source") val recordedSource: String,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "care_plans",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "status")],
)
data class CarePlanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    val title: String,
    val category: String,
    val goals: String,
    val instructions: String?,
    val status: String,
    @ColumnInfo(name = "authored_by") val authoredBy: String,
    @ColumnInfo(name = "approved_by") val approvedBy: String?,
    @ColumnInfo(name = "approved_at") val approvedAt: Long?,
    @ColumnInfo(name = "start_date") val startDateEpochDay: Long,
    @ColumnInfo(name = "target_end_date") val targetEndDateEpochDay: Long?,
    @ColumnInfo(name = "follow_up_date") val followUpDateEpochDay: Long?,
    @ColumnInfo(name = "review_notes") val reviewNotes: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "care_plan_tasks",
    foreignKeys = [
        ForeignKey(entity = CarePlanEntity::class, parentColumns = ["id"], childColumns = ["care_plan_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("care_plan_id"), Index(P, "due_date")],
)
data class CarePlanTaskEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "care_plan_id") val carePlanId: String,
    @ColumnInfo(name = P) val patientId: String,
    val title: String,
    val frequency: String?,
    @ColumnInfo(name = "due_date") val dueDateEpochDay: Long?,
    val status: String,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
    @ColumnInfo(name = "completed_by") val completedBy: String?,
    val notes: String?,
    val position: Int,
)

data class CarePlanRow(
    @Embedded val plan: CarePlanEntity,
    @ColumnInfo(name = "author_name") val authorName: String?,
    @ColumnInfo(name = "approver_name") val approverName: String?,
)
