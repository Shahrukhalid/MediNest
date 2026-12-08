package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A patient's insurance or payer coverage (DB v24). Coverage is deactivated, never deleted. */
@Entity(
    tableName = "patient_insurance",
    foreignKeys = [ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("patient_id", "active")],
)
data class PatientInsuranceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "payer_name") val payerName: String,
    @ColumnInfo(name = "plan_name") val planName: String?,
    @ColumnInfo(name = "member_id") val memberId: String,
    @ColumnInfo(name = "group_number") val groupNumber: String?,
    @ColumnInfo(name = "holder_name") val holderName: String?,
    @ColumnInfo(name = "holder_relation") val holderRelation: String?,
    @ColumnInfo(name = "valid_from_epoch_day") val validFromEpochDay: Long?,
    @ColumnInfo(name = "valid_to_epoch_day") val validToEpochDay: Long?,
    @ColumnInfo(name = "is_primary") val isPrimary: Boolean,
    val active: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

/** Amounts are integers in the currency's minor unit (e.g. paisa, cents) so totals never drift. */
@Entity(
    tableName = "invoices",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientInsuranceEntity::class, parentColumns = ["id"], childColumns = ["insurance_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["clinic_id", "invoice_number"], unique = true),
        Index("patient_id", "issued_at"),
        Index("encounter_id"),
        Index("insurance_id"),
    ],
)
data class InvoiceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "invoice_number") val invoiceNumber: Long,
    @ColumnInfo(name = "encounter_id") val encounterId: String?,
    @ColumnInfo(name = "insurance_id") val insuranceId: String?,
    @ColumnInfo(name = "issued_at") val issuedAt: Long,
    val status: String,
    val currency: String,
    @ColumnInfo(name = "subtotal_minor") val subtotalMinor: Long,
    @ColumnInfo(name = "discount_minor") val discountMinor: Long,
    @ColumnInfo(name = "total_minor") val totalMinor: Long,
    @ColumnInfo(name = "paid_minor") val paidMinor: Long,
    val notes: String?,
    @ColumnInfo(name = "void_reason") val voidReason: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
)

@Entity(
    tableName = "invoice_items",
    foreignKeys = [ForeignKey(entity = InvoiceEntity::class, parentColumns = ["id"], childColumns = ["invoice_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("invoice_id")],
)
data class InvoiceItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "invoice_id") val invoiceId: String,
    val description: String,
    val quantity: Int,
    @ColumnInfo(name = "unit_price_minor") val unitPriceMinor: Long,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "invoice_payments",
    foreignKeys = [ForeignKey(entity = InvoiceEntity::class, parentColumns = ["id"], childColumns = ["invoice_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("invoice_id")],
)
data class InvoicePaymentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "invoice_id") val invoiceId: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val method: String,
    val reference: String?,
    @ColumnInfo(name = "received_at") val receivedAt: Long,
    @ColumnInfo(name = "received_by") val receivedBy: String,
)
