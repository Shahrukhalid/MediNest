package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.MedicationEntity
import com.medinest.professional.core.database.entity.PatientMedicationEntity
import com.medinest.professional.core.database.entity.PrescriptionEntity
import com.medinest.professional.core.database.entity.PrescriptionItemEntity
import com.medinest.professional.core.database.entity.PrescriptionRow
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicationDao {
    // Catalog
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertCatalog(m: MedicationEntity)
    @Update suspend fun updateCatalog(m: MedicationEntity)
    @Query("SELECT * FROM medications WHERE id = :id") suspend fun getCatalog(id: String): MedicationEntity?

    @Query(
        "SELECT * FROM medications WHERE clinic_id = :clinicId AND is_active = 1 AND " +
            "(name_normalized LIKE :like ESCAPE '\\' OR ingredient_normalized LIKE :like ESCAPE '\\') ORDER BY name_normalized LIMIT 30",
    )
    suspend fun searchCatalog(clinicId: String, like: String): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE clinic_id = :clinicId ORDER BY is_active DESC, name_normalized")
    fun observeCatalog(clinicId: String): Flow<List<MedicationEntity>>

    // Prescriptions
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertPrescription(p: PrescriptionEntity)
    @Update suspend fun updatePrescription(p: PrescriptionEntity)
    @Query("SELECT * FROM prescriptions WHERE id = :id") suspend fun getPrescription(id: String): PrescriptionEntity?

    @Query(
        "SELECT p.*, s.full_name AS prescriber_name, (SELECT COUNT(*) FROM prescription_items i WHERE i.prescription_id = p.id) AS item_count " +
            "FROM prescriptions p LEFT JOIN staff_users s ON s.id = p.prescriber_staff_id WHERE p.id = :id",
    )
    fun observePrescription(id: String): Flow<PrescriptionRow?>

    @Query(
        "SELECT p.*, s.full_name AS prescriber_name, (SELECT COUNT(*) FROM prescription_items i WHERE i.prescription_id = p.id) AS item_count " +
            "FROM prescriptions p LEFT JOIN staff_users s ON s.id = p.prescriber_staff_id WHERE p.patient_id = :patientId ORDER BY p.created_at DESC",
    )
    fun observePrescriptions(patientId: String): Flow<List<PrescriptionRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertItem(i: PrescriptionItemEntity)
    @Update suspend fun updateItem(i: PrescriptionItemEntity)
    @Query("DELETE FROM prescription_items WHERE id = :id") suspend fun deleteDraftItem(id: String)
    @Query("SELECT * FROM prescription_items WHERE id = :id") suspend fun getItem(id: String): PrescriptionItemEntity?
    @Query("SELECT * FROM prescription_items WHERE prescription_id = :pid ORDER BY position") suspend fun items(pid: String): List<PrescriptionItemEntity>
    @Query("SELECT * FROM prescription_items WHERE prescription_id = :pid ORDER BY position") fun observeItems(pid: String): Flow<List<PrescriptionItemEntity>>
    @Query("SELECT COALESCE(MAX(position), 0) FROM prescription_items WHERE prescription_id = :pid") suspend fun maxPosition(pid: String): Int

    // Patient medication list
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertPatientMedication(m: PatientMedicationEntity)
    @Update suspend fun updatePatientMedication(m: PatientMedicationEntity)
    @Query("SELECT * FROM patient_medications WHERE id = :id") suspend fun getPatientMedication(id: String): PatientMedicationEntity?

    @Query("SELECT * FROM patient_medications WHERE patient_id = :patientId ORDER BY CASE status WHEN 'ACTIVE' THEN 0 ELSE 1 END, recorded_at DESC")
    fun observePatientMedications(patientId: String): Flow<List<PatientMedicationEntity>>

    @Query("SELECT * FROM patient_medications WHERE patient_id = :patientId ORDER BY recorded_at")
    suspend fun allMedications(patientId: String): List<PatientMedicationEntity>

    @Query("SELECT * FROM patient_medications WHERE patient_id = :patientId AND status = 'ACTIVE'")
    suspend fun activeMedications(patientId: String): List<PatientMedicationEntity>

    @Query("SELECT substance FROM patient_allergies WHERE patient_id = :patientId AND is_active = 1")
    suspend fun activeAllergySubstances(patientId: String): List<String>

    @Query("UPDATE patient_medications SET last_reviewed_at = :at, last_reviewed_by = :by WHERE patient_id = :patientId AND status = 'ACTIVE'")
    suspend fun markReviewed(patientId: String, at: Long, by: String)

    @Query("SELECT `value` FROM vital_signs WHERE patient_id = :patientId AND type = 'WEIGHT' AND entered_in_error = 0 ORDER BY measured_at DESC LIMIT 1")
    suspend fun latestWeightKg(patientId: String): Double?

    @Query("SELECT * FROM patient_medications WHERE patient_id = :patientId AND status = 'ACTIVE' AND refill_alert_enabled = 1 AND remaining_doses IS NOT NULL AND refill_threshold IS NOT NULL AND remaining_doses <= refill_threshold")
    suspend fun lowRefillMedications(patientId: String): List<PatientMedicationEntity>
}
