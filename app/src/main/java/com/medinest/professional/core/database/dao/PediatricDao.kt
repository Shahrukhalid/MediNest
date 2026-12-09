package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.medinest.professional.core.database.entity.DigestionLogEntity
import com.medinest.professional.core.database.entity.FeedingLogEntity
import com.medinest.professional.core.database.entity.GrowthMeasurementEntity
import com.medinest.professional.core.database.entity.GrowthRow
import com.medinest.professional.core.database.entity.MilestoneEntity
import com.medinest.professional.core.database.entity.SleepLogEntity
import com.medinest.professional.core.database.entity.VaccinationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PediatricDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertFeeding(e: FeedingLogEntity)
    @Query("SELECT * FROM feeding_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY fed_at DESC LIMIT 300")
    fun observeFeeding(p: String): Flow<List<FeedingLogEntity>>
    @Query("UPDATE feeding_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p") suspend fun feedingInError(id: String, p: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertSleep(e: SleepLogEntity)
    @Query("SELECT * FROM sleep_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY start_at DESC LIMIT 300")
    fun observeSleep(p: String): Flow<List<SleepLogEntity>>
    @Query("UPDATE sleep_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p") suspend fun sleepInError(id: String, p: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertGrowth(e: GrowthMeasurementEntity)
    @Query(
        "SELECT g.*, s.full_name AS by_name FROM growth_measurements g LEFT JOIN staff_users s ON s.id = g.recorded_by " +
            "WHERE g.patient_id = :p AND g.entered_in_error = 0 ORDER BY g.measured_on DESC, g.recorded_at DESC",
    )
    fun observeGrowth(p: String): Flow<List<GrowthRow>>
    @Query("UPDATE growth_measurements SET entered_in_error = 1 WHERE id = :id AND patient_id = :p") suspend fun growthInError(id: String, p: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertDigestion(e: DigestionLogEntity)
    @Query("SELECT * FROM digestion_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY occurred_at DESC LIMIT 300")
    fun observeDigestion(p: String): Flow<List<DigestionLogEntity>>
    @Query("UPDATE digestion_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p") suspend fun digestionInError(id: String, p: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertVaccination(e: VaccinationEntity)
    @Query("SELECT * FROM vaccinations WHERE id = :id") suspend fun getVaccination(id: String): VaccinationEntity?
    @Query("UPDATE vaccinations SET status = :status, given_on = :givenOn, lot_number = :lot, site = :site WHERE id = :id")
    suspend fun updateVaccination(id: String, status: String, givenOn: Long?, lot: String?, site: String?)
    @Query("SELECT * FROM vaccinations WHERE patient_id = :p ORDER BY COALESCE(given_on, due_on) DESC")
    fun observeVaccinations(p: String): Flow<List<VaccinationEntity>>

    @Query("SELECT * FROM vaccinations WHERE patient_id = :p")
    suspend fun vaccinations(p: String): List<VaccinationEntity>

    @Query("SELECT * FROM vaccinations WHERE patient_id = :p AND status = 'DUE' AND due_on BETWEEN :from AND :to")
    suspend fun dueVaccinations(p: String, from: Long, to: Long): List<VaccinationEntity>

    @Query("SELECT DISTINCT patient_id FROM vaccinations WHERE status = 'DUE' AND due_on BETWEEN :from AND :to")
    suspend fun patientsWithDueVaccines(from: Long, to: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertMilestone(e: MilestoneEntity)
    @Query("SELECT * FROM developmental_milestones WHERE patient_id = :p ORDER BY COALESCE(achieved_on, recorded_at / 86400000) DESC")
    fun observeMilestones(p: String): Flow<List<MilestoneEntity>>
}
