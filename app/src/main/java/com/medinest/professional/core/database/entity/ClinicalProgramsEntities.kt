package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

private const val P = "patient_id"

@Entity(
    tableName = "chronic_care_targets",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["approved_by_doctor_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "active"), Index("approved_by_doctor_id")],
)
data class ChronicCareTargetEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "condition_type") val conditionType: String,
    @ColumnInfo(name = "target_label") val targetLabel: String,
    @ColumnInfo(name = "target_min") val targetMin: Double?,
    @ColumnInfo(name = "target_max") val targetMax: Double?,
    val unit: String,
    val notes: String?,
    @ColumnInfo(name = "approved_by_doctor_id") val approvedByDoctorId: String?,
    @ColumnInfo(name = "approved_at") val approvedAt: Long?,
    val active: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "chronic_metric_logs",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = ChronicCareTargetEntity::class, parentColumns = ["id"], childColumns = ["target_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "recorded_at"), Index("target_id")],
)
data class ChronicMetricLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "target_id") val targetId: String?,
    @ColumnInfo(name = "condition_type") val conditionType: String,
    @ColumnInfo(name = "metric_name") val metricName: String,
    @ColumnInfo(name = "value_num") val valueNum: Double,
    @ColumnInfo(name = "value2_num") val value2Num: Double?,
    val unit: String,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "entry_source") val entrySource: String,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "preventive_items",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(P, "due_on_epoch_day")],
)
data class PreventiveItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    val kind: String,
    val title: String,
    val detail: String,
    @ColumnInfo(name = "due_on_epoch_day") val dueOnEpochDay: Long?,
    @ColumnInfo(name = "completed_on_epoch_day") val completedOnEpochDay: Long?,
    val status: String,
    @ColumnInfo(name = "risk_level") val riskLevel: String?,
    @ColumnInfo(name = "family_relation") val familyRelation: String?,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "family_caregiver_links",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["related_patient_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "active"), Index("related_patient_id")],
)
data class FamilyCaregiverLinkEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "related_patient_id") val relatedPatientId: String?,
    @ColumnInfo(name = "caregiver_name") val caregiverName: String,
    val relationship: String,
    val phone: String?,
    @ColumnInfo(name = "consent_granted") val consentGranted: Boolean,
    @ColumnInfo(name = "consent_recorded_at") val consentRecordedAt: Long?,
    @ColumnInfo(name = "can_log_care") val canLogCare: Boolean,
    @ColumnInfo(name = "can_receive_reminders") val canReceiveReminders: Boolean,
    @ColumnInfo(name = "can_view_clinical_summary") val canViewClinicalSummary: Boolean,
    val active: Boolean,
    val notes: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "referrals",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = MedicalDocumentEntity::class, parentColumns = ["id"], childColumns = ["document_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "created_at"), Index("encounter_id"), Index("document_id")],
)
data class ReferralEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "encounter_id") val encounterId: String?,
    @ColumnInfo(name = "document_id") val documentId: String?,
    val specialty: String,
    @ColumnInfo(name = "referred_to_name") val referredToName: String,
    @ColumnInfo(name = "referred_to_facility") val referredToFacility: String?,
    val priority: String,
    val status: String,
    val reason: String,
    @ColumnInfo(name = "clinical_summary") val clinicalSummary: String?,
    @ColumnInfo(name = "outcome_notes") val outcomeNotes: String?,
    @ColumnInfo(name = "outcome_at") val outcomeAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "clinic_visits",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = AppointmentEntity::class, parentColumns = ["id"], childColumns = ["appointment_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["assigned_doctor_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("stage", "checked_in_at"), Index(P), Index("appointment_id"), Index("encounter_id"), Index("assigned_doctor_id")],
)
data class ClinicVisitEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "appointment_id") val appointmentId: String?,
    @ColumnInfo(name = "encounter_id") val encounterId: String?,
    @ColumnInfo(name = "checked_in_at") val checkedInAt: Long,
    @ColumnInfo(name = "triage_acuity") val triageAcuity: String,
    @ColumnInfo(name = "triage_notes") val triageNotes: String?,
    @ColumnInfo(name = "chief_complaint") val chiefComplaint: String?,
    val stage: String,
    @ColumnInfo(name = "assigned_doctor_id") val assignedDoctorId: String?,
    @ColumnInfo(name = "discharge_summary") val dischargeSummary: String?,
    @ColumnInfo(name = "follow_up_instructions") val followUpInstructions: String?,
    @ColumnInfo(name = "discharged_at") val dischargedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "rehab_plans",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["approved_by_doctor_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "status"), Index("approved_by_doctor_id")],
)
data class RehabPlanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = P) val patientId: String,
    val title: String,
    @ColumnInfo(name = "injury_or_condition") val injuryOrCondition: String,
    val goals: String,
    val frequency: String,
    @ColumnInfo(name = "approved_by_doctor_id") val approvedByDoctorId: String?,
    @ColumnInfo(name = "approved_at") val approvedAt: Long?,
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "rehab_exercises",
    foreignKeys = [ForeignKey(entity = RehabPlanEntity::class, parentColumns = ["id"], childColumns = ["plan_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("plan_id")],
)
data class RehabExerciseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "plan_id") val planId: String,
    val name: String,
    val sets: Int,
    val reps: Int,
    @ColumnInfo(name = "duration_min") val durationMin: Int?,
    val instructions: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "rehab_sessions",
    foreignKeys = [
        ForeignKey(entity = RehabPlanEntity::class, parentColumns = ["id"], childColumns = ["plan_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = [P], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(P, "session_at"), Index("plan_id")],
)
data class RehabSessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "plan_id") val planId: String,
    @ColumnInfo(name = P) val patientId: String,
    @ColumnInfo(name = "session_at") val sessionAt: Long,
    @ColumnInfo(name = "mobility_score") val mobilityScore: Int,
    @ColumnInfo(name = "pain_score") val painScore: Int,
    @ColumnInfo(name = "milestone_note") val milestoneNote: String?,
    @ColumnInfo(name = "completed_exercises") val completedExercises: Int,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)
