package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Patients are never hard-deleted; [isArchived] hides them. Child records therefore use RESTRICT. */
@Entity(
    tableName = "patients",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["responsible_staff_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["clinic_id", "patient_number"], unique = true),
        Index("name_normalized"),
        Index("phone_digits"),
        Index("responsible_staff_id"),
        Index("date_of_birth"),
    ],
)
data class PatientEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "patient_number") val patientNumber: Long,
    @ColumnInfo(name = "full_name") val fullName: String,
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,
    @ColumnInfo(name = "date_of_birth") val dateOfBirthEpochDay: Long,
    val sex: String,
    val phone: String?,
    @ColumnInfo(name = "phone_digits") val phoneDigits: String?,
    val email: String?,
    val address: String?,
    @ColumnInfo(name = "blood_group") val bloodGroup: String?,
    @ColumnInfo(name = "responsible_staff_id") val responsibleStaffId: String?,
    val notes: String?,
    @ColumnInfo(name = "registered_at") val registeredAt: Long,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
    /** Encrypted photo in DocumentStore as "path|sha256"; null when none. */
    @ColumnInfo(name = "photo_ref") val photoRef: String? = null,
    /** Gestational age at birth in completed weeks (22–42) when recorded; enables WHO/AAP prematurity correction (< 24 months). */
    @ColumnInfo(name = "gestational_age_weeks") val gestationalAgeWeeks: Int? = null,
)

@Entity(
    tableName = "patient_contacts",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id")],
)
data class PatientContactEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val name: String,
    val relationship: String?,
    val phone: String?,
    @ColumnInfo(name = "is_emergency") val isEmergency: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
)

@Entity(
    tableName = "patient_allergies",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id")],
)
data class PatientAllergyEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val substance: String,
    val reaction: String?,
    val severity: String,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

@Entity(
    tableName = "medical_conditions",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id")],
)
data class MedicalConditionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val name: String,
    val status: String,
    val notes: String?,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
)

/** Additional doctors allowed to manage a patient besides the responsible practitioner. */
@Entity(
    tableName = "staff_patient_access",
    primaryKeys = ["patient_id", "staff_id"],
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["staff_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("staff_id")],
)
data class StaffPatientAccessEntity(
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "staff_id") val staffId: String,
    @ColumnInfo(name = "granted_at") val grantedAt: Long,
    @ColumnInfo(name = "granted_by") val grantedBy: String?,
)

@Entity(
    tableName = "consent_records",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id")],
)
data class ConsentRecordEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "consent_type") val consentType: String,
    val granted: Boolean,
    val notes: String?,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
    /** Which AI provider the consent covers (Phase B). Null on records made before provider choice existed. */
    @ColumnInfo(name = "provider_scope") val providerScope: String? = null,
)

data class PatientListRow(
    @Embedded val patient: PatientEntity,
    @ColumnInfo(name = "allergy_count") val allergyCount: Int,
)

data class TimelineRow(
    @ColumnInfo(name = "act") val action: String,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "actor_name") val actorName: String?,
)
