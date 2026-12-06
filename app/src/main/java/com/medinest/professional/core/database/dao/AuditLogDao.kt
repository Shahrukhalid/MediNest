package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.medinest.professional.core.database.entity.AuditLogEntity
import kotlinx.coroutines.flow.Flow

/** Insert and read only. There is intentionally no update or delete. */
@Dao
interface AuditLogDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: AuditLogEntity)

    @Query("SELECT hash FROM audit_logs WHERE hash IS NOT NULL ORDER BY rowid DESC LIMIT 1")
    suspend fun lastHash(): String?

    /** Chained entries in insertion order, for integrity verification. */
    @Query("SELECT * FROM audit_logs WHERE hash IS NOT NULL ORDER BY rowid LIMIT :limit OFFSET :offset")
    suspend fun chained(limit: Int, offset: Int): List<AuditLogEntity>

    @Query("SELECT COUNT(*) FROM audit_logs")
    fun observeCount(): Flow<Int>

    @Query(
        "SELECT l.*, s.full_name AS actor_name FROM audit_logs l LEFT JOIN staff_users s ON s.id = l.actor_staff_id " +
            "WHERE (:action IS NULL OR l.`action` = :action) AND (:actor IS NULL OR l.actor_staff_id = :actor) " +
            "ORDER BY l.occurred_at_epoch_ms DESC LIMIT :limit",
    )
    fun observeLog(action: String?, actor: String?, limit: Int): Flow<List<com.medinest.professional.core.database.entity.AuditRow>>

    @Query("SELECT DISTINCT `action` FROM audit_logs ORDER BY `action`")
    suspend fun actions(): List<String>

    @Query("SELECT * FROM audit_logs WHERE entity_type = :type AND entity_id = :id ORDER BY occurred_at_epoch_ms DESC")
    fun observeForEntity(type: String, id: String): Flow<List<AuditLogEntity>>
}
