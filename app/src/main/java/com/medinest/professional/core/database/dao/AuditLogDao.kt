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

    @Query("SELECT COUNT(*) FROM audit_logs")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM audit_logs WHERE entity_type = :type AND entity_id = :id ORDER BY occurred_at_epoch_ms DESC")
    fun observeForEntity(type: String, id: String): Flow<List<AuditLogEntity>>
}
