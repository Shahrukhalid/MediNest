package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Clinic-maintained medicine catalog (regional catalogs / RxNorm lookups come later). */
@Entity(
    tableName = "medications",
    foreignKeys = [ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("clinic_id", "name_normalized"), Index("ingredient_normalized")],
)
data class MedicationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    val name: String,
    @ColumnInfo(name = "name_normalized") val nameNormalized: String,
    @ColumnInfo(name = "active_ingredient") val activeIngredient: String,
    @ColumnInfo(name = "ingredient_normalized") val ingredientNormalized: String,
    val strength: String?,
    val form: String?,
    @ColumnInfo(name = "default_route") val defaultRoute: String?,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
)

/** Issued prescriptions are immutable; a mistake is corrected by cancelling with a reason and issuing a new one. */
@Entity(
    tableName = "prescriptions",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["prescriber_staff_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("clinic_id"), Index("patient_id", "created_at"), Index("encounter_id"), Index("prescriber_staff_id")],
)
data class PrescriptionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "encounter_id") val encounterId: String?,
    @ColumnInfo(name = "prescriber_staff_id") val prescriberStaffId: String,
    val status: String,
    @ColumnInfo(name = "pharmacy_notes") val pharmacyNotes: String?,
    @ColumnInfo(name = "issued_at") val issuedAt: Long?,
    @ColumnInfo(name = "cancel_reason") val cancelReason: String?,
    @ColumnInfo(name = "cancelled_at") val cancelledAt: Long?,
    @ColumnInfo(name = "cancelled_by") val cancelledBy: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "prescription_items",
    foreignKeys = [
        ForeignKey(entity = PrescriptionEntity::class, parentColumns = ["id"], childColumns = ["prescription_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = MedicationEntity::class, parentColumns = ["id"], childColumns = ["medication_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("prescription_id"), Index("medication_id")],
)
data class PrescriptionItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "prescription_id") val prescriptionId: String,
    @ColumnInfo(name = "medication_id") val medicationId: String?,
    val position: Int,
    @ColumnInfo(name = "medicine_name") val medicineName: String,
    @ColumnInfo(name = "active_ingredient") val activeIngredient: String,
    val strength: String?,
    val dosage: String,
    val route: String,
    val frequency: String,
    val duration: String,
    val quantity: String,
    val instructions: String?,
    @ColumnInfo(name = "warnings_json") val warnings: String?,
    @ColumnInfo(name = "override_reason") val overrideReason: String?,
)

/** The patient's medication list: issued prescriptions plus external and patient-reported medicines. */
@Entity(
    tableName = "patient_medications",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PrescriptionItemEntity::class, parentColumns = ["id"], childColumns = ["prescription_item_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id", "status"), Index("prescription_item_id")],
)
data class PatientMedicationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "prescription_item_id") val prescriptionItemId: String?,
    @ColumnInfo(name = "medicine_name") val medicineName: String,
    @ColumnInfo(name = "active_ingredient") val activeIngredient: String,
    val strength: String?,
    val dosage: String?,
    val route: String?,
    val frequency: String?,
    val status: String,
    val source: String,
    @ColumnInfo(name = "started_on") val startedOn: Long?,
    @ColumnInfo(name = "stopped_on") val stoppedOn: Long?,
    @ColumnInfo(name = "stop_reason") val stopReason: String?,
    val notes: String?,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
    @ColumnInfo(name = "recorded_by") val recordedBy: String?,
    @ColumnInfo(name = "last_reviewed_at") val lastReviewedAt: Long?,
    @ColumnInfo(name = "last_reviewed_by") val lastReviewedBy: String?,
    @ColumnInfo(name = "remaining_doses") val remainingDoses: Int? = null,
    @ColumnInfo(name = "refill_threshold") val refillThreshold: Int? = null,
    @ColumnInfo(name = "refill_alert_enabled", defaultValue = "0") val refillAlertEnabled: Boolean = false,
    @ColumnInfo(name = "last_refilled_at") val lastRefilledAt: Long? = null,
)

data class PrescriptionRow(
    @Embedded val p: PrescriptionEntity,
    @ColumnInfo(name = "prescriber_name") val prescriberName: String?,
    @ColumnInfo(name = "item_count") val itemCount: Int,
)
