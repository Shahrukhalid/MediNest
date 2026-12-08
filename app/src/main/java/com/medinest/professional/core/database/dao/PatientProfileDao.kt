package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.medinest.professional.core.database.entity.PatientEmergencyInfoEntity
import com.medinest.professional.core.database.entity.PatientTagEntity
import com.medinest.professional.core.database.entity.SocialHistoryEntity
import com.medinest.professional.core.database.entity.SurgicalHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PatientProfileDao {
    @Query("SELECT * FROM patient_emergency_info WHERE patient_id = :patientId")
    fun observeEmergency(patientId: String): Flow<PatientEmergencyInfoEntity?>

    @Query("SELECT * FROM patient_emergency_info WHERE patient_id = :patientId")
    suspend fun getEmergency(patientId: String): PatientEmergencyInfoEntity?

    @Upsert
    suspend fun upsertEmergency(e: PatientEmergencyInfoEntity)

    @Query("SELECT * FROM patient_tags WHERE patient_id = :patientId AND active = 1 ORDER BY is_alert DESC, label")
    fun observeTags(patientId: String): Flow<List<PatientTagEntity>>

    @Query("SELECT * FROM patient_tags WHERE patient_id = :patientId AND active = 1")
    suspend fun activeTags(patientId: String): List<PatientTagEntity>

    @Query("SELECT * FROM patient_tags WHERE id = :id")
    suspend fun getTag(id: String): PatientTagEntity?

    @Insert
    suspend fun insertTag(t: PatientTagEntity)

    @Update
    suspend fun updateTag(t: PatientTagEntity)

    @Query("SELECT * FROM surgical_history WHERE patient_id = :patientId AND entered_in_error = 0 ORDER BY performed_on_epoch_day DESC, created_at DESC")
    fun observeSurgical(patientId: String): Flow<List<SurgicalHistoryEntity>>

    @Query("SELECT * FROM surgical_history WHERE id = :id")
    suspend fun getSurgical(id: String): SurgicalHistoryEntity?

    @Insert
    suspend fun insertSurgical(s: SurgicalHistoryEntity)

    @Update
    suspend fun updateSurgical(s: SurgicalHistoryEntity)

    @Query("SELECT * FROM social_history WHERE patient_id = :patientId")
    fun observeSocial(patientId: String): Flow<SocialHistoryEntity?>

    @Upsert
    suspend fun upsertSocial(s: SocialHistoryEntity)
}
