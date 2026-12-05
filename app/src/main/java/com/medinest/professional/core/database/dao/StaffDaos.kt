package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ClinicDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(clinic: ClinicEntity)

    @Update
    suspend fun update(clinic: ClinicEntity)

    @Query("SELECT * FROM clinics WHERE id = :id")
    suspend fun getById(id: String): ClinicEntity?

    @Query("SELECT * FROM clinics WHERE id = :id")
    fun observeById(id: String): Flow<ClinicEntity?>
}

@Dao
interface StaffDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(staff: StaffUserEntity)

    @Update
    suspend fun update(staff: StaffUserEntity)

    @Query("SELECT * FROM staff_users WHERE username = :username")
    suspend fun findByUsername(username: String): StaffUserEntity?

    @Query("SELECT * FROM staff_users WHERE id = :id")
    suspend fun findById(id: String): StaffUserEntity?

    @Query("SELECT * FROM staff_users WHERE clinic_id = :clinicId ORDER BY is_active DESC, full_name COLLATE NOCASE")
    fun observeByClinic(clinicId: String): Flow<List<StaffUserEntity>>

    @Query("SELECT COUNT(*) FROM staff_users")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM staff_users")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM staff_users WHERE clinic_id = :clinicId AND is_administrator = 1 AND is_active = 1")
    suspend fun countActiveAdmins(clinicId: String): Int
}
