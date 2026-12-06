package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Append-only record of who did what to which record and when.
 * Holds identifiers and action names only; never clinical free text.
 */
@Entity(
    tableName = "audit_logs",
    indices = [Index("entity_type", "entity_id"), Index("occurred_at_epoch_ms"), Index("actor_staff_id")],
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "actor_staff_id") val actorStaffId: String?,
    @ColumnInfo(name = "action") val action: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String?,
    @ColumnInfo(name = "occurred_at_epoch_ms") val occurredAtEpochMs: Long,
    @ColumnInfo(name = "device_id") val deviceId: String?,
)

data class AuditRow(@androidx.room.Embedded val log: AuditLogEntity, @ColumnInfo(name = "actor_name") val actorName: String?)
