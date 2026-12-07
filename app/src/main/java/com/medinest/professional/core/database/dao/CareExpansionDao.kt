package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.medinest.professional.core.database.entity.ActiveSleepTimerEntity
import com.medinest.professional.core.database.entity.CarePlanEntity
import com.medinest.professional.core.database.entity.CarePlanRow
import com.medinest.professional.core.database.entity.CarePlanTaskEntity
import com.medinest.professional.core.database.entity.DietaryRestrictionEntity
import com.medinest.professional.core.database.entity.HydrationLogEntity
import com.medinest.professional.core.database.entity.MaternalHealthEntity
import com.medinest.professional.core.database.entity.MentalWellnessEntity
import com.medinest.professional.core.database.entity.NutritionLogEntity
import com.medinest.professional.core.database.entity.PhysicalActivityLogEntity
import com.medinest.professional.core.database.entity.SymptomLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CareExpansionDao {
    // Active sleep timer
    @Upsert suspend fun upsertSleepTimer(t: ActiveSleepTimerEntity)
    @Query("SELECT * FROM active_sleep_timers WHERE patient_id = :p") fun observeSleepTimer(p: String): Flow<ActiveSleepTimerEntity?>
    @Query("SELECT * FROM active_sleep_timers WHERE patient_id = :p") suspend fun getSleepTimer(p: String): ActiveSleepTimerEntity?
    @Query("DELETE FROM active_sleep_timers WHERE patient_id = :p") suspend fun clearSleepTimer(p: String)

    // Nutrition & dietary restrictions
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertNutrition(e: NutritionLogEntity)
    @Query("SELECT * FROM nutrition_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at DESC LIMIT 300")
    fun observeNutrition(p: String): Flow<List<NutritionLogEntity>>
    @Query("UPDATE nutrition_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun nutritionInError(id: String, p: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertDietaryRestriction(e: DietaryRestrictionEntity)
    @Query("SELECT * FROM dietary_restrictions WHERE patient_id = :p ORDER BY is_active DESC, recorded_at DESC")
    fun observeDietaryRestrictions(p: String): Flow<List<DietaryRestrictionEntity>>
    @Query("UPDATE dietary_restrictions SET is_active = :active WHERE id = :id AND patient_id = :p")
    suspend fun setDietaryRestrictionActive(id: String, p: String, active: Boolean): Int

    // Hydration
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertHydration(e: HydrationLogEntity)
    @Query("SELECT * FROM hydration_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at DESC LIMIT 300")
    fun observeHydration(p: String): Flow<List<HydrationLogEntity>>
    @Query("UPDATE hydration_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun hydrationInError(id: String, p: String): Int

    // Symptoms
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertSymptom(e: SymptomLogEntity)
    @Query("SELECT * FROM symptom_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY occurred_at DESC LIMIT 300")
    fun observeSymptoms(p: String): Flow<List<SymptomLogEntity>>
    @Query("UPDATE symptom_logs SET status = :status WHERE id = :id AND patient_id = :p")
    suspend fun updateSymptomStatus(id: String, p: String, status: String): Int
    @Query("UPDATE symptom_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun symptomInError(id: String, p: String): Int

    // Physical activity
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertPhysicalActivity(e: PhysicalActivityLogEntity)
    @Query("SELECT * FROM physical_activity_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at DESC LIMIT 300")
    fun observePhysicalActivity(p: String): Flow<List<PhysicalActivityLogEntity>>
    @Query("UPDATE physical_activity_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun physicalActivityInError(id: String, p: String): Int

    // Maternal health
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertMaternal(e: MaternalHealthEntity)
    @Query("SELECT * FROM maternal_health_records WHERE patient_id = :p AND entered_in_error = 0 ORDER BY recorded_date DESC, recorded_at DESC LIMIT 200")
    fun observeMaternal(p: String): Flow<List<MaternalHealthEntity>>
    @Query("SELECT COUNT(*) FROM maternal_health_records WHERE patient_id = :p AND entered_in_error = 0")
    suspend fun countMaternal(p: String): Int
    @Query("UPDATE maternal_health_records SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun maternalInError(id: String, p: String): Int

    // Mental wellness
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertMentalWellness(e: MentalWellnessEntity)
    @Query("SELECT * FROM mental_wellness_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at DESC LIMIT 200")
    fun observeMentalWellness(p: String): Flow<List<MentalWellnessEntity>>
    @Query("UPDATE mental_wellness_logs SET entered_in_error = 1 WHERE id = :id AND patient_id = :p")
    suspend fun mentalWellnessInError(id: String, p: String): Int

    // Care plans & tasks
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertCarePlan(e: CarePlanEntity)
    @Update suspend fun updateCarePlan(e: CarePlanEntity)
    @Query("SELECT * FROM care_plans WHERE id = :id") suspend fun getCarePlan(id: String): CarePlanEntity?
    @Query(
        "SELECT c.*, a.full_name AS author_name, p.full_name AS approver_name FROM care_plans c " +
            "LEFT JOIN staff_users a ON a.id = c.authored_by LEFT JOIN staff_users p ON p.id = c.approved_by " +
            "WHERE c.patient_id = :patientId ORDER BY CASE c.status WHEN 'APPROVED' THEN 0 WHEN 'DRAFT' THEN 1 ELSE 2 END, c.updated_at DESC",
    )
    fun observeCarePlans(patientId: String): Flow<List<CarePlanRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertCarePlanTask(t: CarePlanTaskEntity)
    @Update suspend fun updateCarePlanTask(t: CarePlanTaskEntity)
    @Query("SELECT * FROM care_plan_tasks WHERE id = :id") suspend fun getCarePlanTask(id: String): CarePlanTaskEntity?
    @Query("SELECT * FROM care_plan_tasks WHERE patient_id = :patientId ORDER BY position, due_date")
    fun observeCarePlanTasks(patientId: String): Flow<List<CarePlanTaskEntity>>
    @Query("SELECT COALESCE(MAX(position), 0) FROM care_plan_tasks WHERE care_plan_id = :planId")
    suspend fun maxTaskPosition(planId: String): Int
}
