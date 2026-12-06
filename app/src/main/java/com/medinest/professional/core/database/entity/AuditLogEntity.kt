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
    /** Hash chain (Phase B): each entry commits to the previous one, so edits or deletions are detectable. */
    @ColumnInfo(name = "prev_hash") val prevHash: String? = null,
    @ColumnInfo(name = "hash") val hash: String? = null,
)

data class AuditRow(@androidx.room.Embedded val log: AuditLogEntity, @ColumnInfo(name = "actor_name") val actorName: String?)

/** Tamper-evident chain over audit entries: SHA-256 of the previous hash and this entry's fields. */
object AuditChain {
    const val GENESIS = "genesis"
    fun hash(prev: String, id: String, actor: String?, action: String, type: String, entityId: String?, at: Long): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(listOf(prev, id, actor.orEmpty(), action, type, entityId.orEmpty(), at.toString()).joinToString("\u001F").toByteArray())
            .joinToString("") { "%02x".format(it) }
}
