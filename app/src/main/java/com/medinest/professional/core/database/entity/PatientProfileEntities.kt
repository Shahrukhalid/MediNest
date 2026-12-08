package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** One row per patient: identifiers, language, organ donation, advance directive and a critical alert (DB v23). */
@Entity(
    tableName = "patient_emergency_info",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
)
data class PatientEmergencyInfoEntity(
    @PrimaryKey @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "national_id") val nationalId: String?,
    @ColumnInfo(name = "passport_number") val passportNumber: String?,
    @ColumnInfo(name = "preferred_language") val preferredLanguage: String?,
    @ColumnInfo(name = "organ_donor") val organDonor: Boolean?,
    @ColumnInfo(name = "advance_directive") val advanceDirective: String,
    @ColumnInfo(name = "directive_notes") val directiveNotes: String?,
    @ColumnInfo(name = "critical_alert") val criticalAlert: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String,
)

@Entity(
    tableName = "patient_tags",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id", "active")],
)
data class PatientTagEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val label: String,
    val color: String,
    @ColumnInfo(name = "is_alert") val isAlert: Boolean,
    val active: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "surgical_history",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id")],
)
data class SurgicalHistoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "procedure_name") val procedureName: String,
    @ColumnInfo(name = "performed_on_epoch_day") val performedOnEpochDay: Long?,
    val facility: String?,
    val complications: String?,
    val notes: String?,
    @ColumnInfo(name = "entered_in_error") val enteredInError: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

/** One row per patient: smoking, alcohol, substances, occupation, activity, diet and living situation. */
@Entity(
    tableName = "social_history",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
)
data class SocialHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "patient_id") val patientId: String,
    val smoking: String,
    @ColumnInfo(name = "pack_years") val packYears: Double?,
    val alcohol: String,
    @ColumnInfo(name = "substance_use") val substanceUse: String?,
    val occupation: String?,
    @ColumnInfo(name = "physical_activity") val physicalActivity: String?,
    val diet: String?,
    @ColumnInfo(name = "living_situation") val livingSituation: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String,
)
