package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.medinest.professional.core.database.entity.RecordChunkEntity

@Dao
interface RecordChunkDao {
    @Query("SELECT * FROM record_chunks WHERE patient_id = :patientId ORDER BY source_kind, source_id, position")
    suspend fun forPatient(patientId: String): List<RecordChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(chunks: List<RecordChunkEntity>)

    @Query("DELETE FROM record_chunks WHERE id IN (:ids)") suspend fun delete(ids: List<String>)

    @Query("DELETE FROM record_chunks") suspend fun clear()

    @Query("SELECT COUNT(*) FROM record_chunks") suspend fun count(): Int
}
