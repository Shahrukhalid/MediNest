package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "clinics")
data class ClinicEntity(
    @PrimaryKey val id: String,
    val name: String,
    val address: String?,
    val phone: String?,
    val email: String?,
    @ColumnInfo(name = "working_hours") val workingHours: String?,
    val timezone: String,
    @ColumnInfo(name = "logo_path") val logoPath: String?,
    @ColumnInfo(name = "practitioner_info") val practitionerInfo: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
)

/**
 * Local staff account. Roles are a fixed enum stored as text (see docs: a lookup table adds nothing
 * while permissions are defined in code). Credentials are PBKDF2 hashes; plaintext is never stored.
 */
@Entity(
    tableName = "staff_users",
    foreignKeys = [
        ForeignKey(entity = ClinicEntity::class, parentColumns = ["id"], childColumns = ["clinic_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index(value = ["username"], unique = true), Index("clinic_id")],
)
data class StaffUserEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "clinic_id") val clinicId: String,
    @ColumnInfo(name = "full_name") val fullName: String,
    val username: String,
    val role: String,
    @ColumnInfo(name = "is_administrator") val isAdministrator: Boolean,
    @ColumnInfo(name = "password_hash") val passwordHash: String,
    @ColumnInfo(name = "password_salt") val passwordSalt: String,
    @ColumnInfo(name = "hash_iterations") val hashIterations: Int,
    @ColumnInfo(name = "is_active") val isActive: Boolean,
    @ColumnInfo(name = "failed_attempts") val failedAttempts: Int,
    @ColumnInfo(name = "locked_until") val lockedUntil: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "updated_by") val updatedBy: String?,
)
