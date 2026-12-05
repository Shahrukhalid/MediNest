package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A consultation. Drafts may be edited by their author; once FINALIZED the row is only changed through
 * [EncounterAmendmentEntity] records that keep the previous value, who changed it and why.
 */
@Entity(
    tableName = "clinical_encounters",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["doctor_staff_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("clinic_id"), Index("patient_id", "encounter_at"), Index("doctor_staff_id"), Index("follow_up_date")],
)
data class EncounterEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "doctor_staff_id") val doctorStaffId: String,
    @ColumnInfo(name = "encounter_at") val encounterAt: Long,
    val status: String,
    @ColumnInfo(name = "chief_complaint") val chiefComplaint: String,
    val symptoms: String,
    @ColumnInfo(name = "symptom_duration") val symptomDuration: String,
    @ColumnInfo(name = "relevant_history") val relevantHistory: String,
    @ColumnInfo(name = "examination_findings") val examinationFindings: String,
    val assessment: String,
    @ColumnInfo(name = "treatment_plan") val treatmentPlan: String,
    @ColumnInfo(name = "follow_up_instructions") val followUpInstructions: String,
    @ColumnInfo(name = "follow_up_date") val followUpDate: Long?,
    val notes: String,
    val version: Int,
    @ColumnInfo(name = "finalized_at") val finalizedAt: Long?,
    @ColumnInfo(name = "finalized_by") val finalizedBy: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
)

@Entity(
    tableName = "encounter_amendments",
    foreignKeys = [ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("encounter_id")],
)
data class EncounterAmendmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "encounter_id") val encounterId: String,
    val field: String,
    @ColumnInfo(name = "old_value") val oldValue: String,
    @ColumnInfo(name = "new_value") val newValue: String,
    val reason: String,
    @ColumnInfo(name = "amended_at") val amendedAt: Long,
    @ColumnInfo(name = "amended_by") val amendedBy: String?,
)

@Entity(
    tableName = "diagnoses",
    foreignKeys = [
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("encounter_id"), Index("patient_id")],
)
data class DiagnosisEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "encounter_id") val encounterId: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val description: String,
    val code: String?,
    val certainty: String,
    @ColumnInfo(name = "is_primary") val isPrimary: Boolean,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
)

/** One observation per row. Blood pressure stores systolic in [value] and diastolic in [value2]. */
@Entity(
    tableName = "vital_signs",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id", "type", "measured_at"), Index("encounter_id")],
)
data class VitalSignEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "encounter_id") val encounterId: String?,
    val type: String,
    val value: Double,
    val value2: Double?,
    val unit: String,
    @ColumnInfo(name = "measured_at") val measuredAt: Long,
    val source: String,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

data class EncounterRow(
    @androidx.room.Embedded val e: EncounterEntity,
    @ColumnInfo(name = "doctor_name") val doctorName: String?,
)

data class AmendmentRow(
    @androidx.room.Embedded val a: EncounterAmendmentEntity,
    @ColumnInfo(name = "by_name") val byName: String?,
)

data class VitalRow(
    @androidx.room.Embedded val v: VitalSignEntity,
    @ColumnInfo(name = "by_name") val byName: String?,
)
