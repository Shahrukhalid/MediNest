package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.medinest.professional.core.database.entity.ReferenceCacheEntity

@Dao
interface ReferenceCacheDao {
    @Query("SELECT * FROM reference_cache WHERE cache_key = :key") suspend fun get(key: String): ReferenceCacheEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(e: ReferenceCacheEntity)
    @Query("DELETE FROM reference_cache") suspend fun clear()
}
