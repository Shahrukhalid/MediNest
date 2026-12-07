package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "appointments",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["practitioner_staff_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("clinic_id", "start_utc"), Index("patient_id"), Index("practitioner_staff_id", "start_utc"), Index("series_id")],
)
data class AppointmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "patient_id") val patientId: String?,
    @ColumnInfo(name = "practitioner_staff_id") val practitionerStaffId: String?,
    @ColumnInfo(name = "appointment_type") val type: String,
    val title: String,
    @ColumnInfo(name = "start_utc") val startUtc: Long,
    @ColumnInfo(name = "end_utc") val endUtc: Long,
    @ColumnInfo(name = "zone_id") val zoneId: String,
    val status: String,
    @ColumnInfo(name = "reminder_minutes") val reminderMinutes: Int?,
    val notes: String?,
    @ColumnInfo(name = "cancel_reason") val cancelReason: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
    @ColumnInfo(name = "series_id") val seriesId: String? = null,
    @ColumnInfo(name = "recurrence_rule") val recurrenceRule: String? = null,
    @ColumnInfo(name = "recurrence_end_utc") val recurrenceEndUtc: Long? = null,
)

data class AppointmentRow(
    @Embedded val a: AppointmentEntity,
    @ColumnInfo(name = "patient_name") val patientName: String?,
    @ColumnInfo(name = "practitioner_name") val practitionerName: String?,
)
