package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.AmendmentRow
import com.medinest.professional.core.database.entity.DiagnosisEntity
import com.medinest.professional.core.database.entity.EncounterAmendmentEntity
import com.medinest.professional.core.database.entity.EncounterEntity
import com.medinest.professional.core.database.entity.EncounterRow
import com.medinest.professional.core.database.entity.VitalRow
import com.medinest.professional.core.database.entity.VitalSignEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ClinicalDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertEncounter(e: EncounterEntity)
    @Update suspend fun updateEncounter(e: EncounterEntity)

    @Query("SELECT * FROM clinical_encounters WHERE id = :id")
    suspend fun getEncounter(id: String): EncounterEntity?

    @Query(
        "SELECT e.*, s.full_name AS doctor_name FROM clinical_encounters e LEFT JOIN staff_users s ON s.id = e.doctor_staff_id " +
            "WHERE e.id = :id",
    )
    fun observeEncounter(id: String): Flow<EncounterRow?>

    @Query(
        "SELECT e.*, s.full_name AS doctor_name FROM clinical_encounters e LEFT JOIN staff_users s ON s.id = e.doctor_staff_id " +
            "WHERE e.patient_id = :patientId ORDER BY e.encounter_at DESC",
    )
    fun observeEncountersForPatient(patientId: String): Flow<List<EncounterRow>>

    /**
     * Finalized consultations with a follow-up on or after [fromEpochDay]. When [restrictTo] is set (non-admin doctor),
     * only that doctor's own patients and granted patients count.
     */
    @Query(
        "SELECT COUNT(*) FROM clinical_encounters e JOIN patients p ON p.id = e.patient_id " +
            "WHERE e.clinic_id = :clinicId AND e.status = 'FINALIZED' AND e.follow_up_date >= :fromEpochDay AND p.is_archived = 0 " +
            "AND (:restrictTo IS NULL OR p.responsible_staff_id = :restrictTo OR EXISTS " +
            "(SELECT 1 FROM staff_patient_access x WHERE x.patient_id = p.id AND x.staff_id = :restrictTo))",
    )
    fun observePendingFollowUps(clinicId: String, fromEpochDay: Long, restrictTo: String?): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAmendment(a: EncounterAmendmentEntity)

    @Query(
        "SELECT a.*, s.full_name AS by_name FROM encounter_amendments a LEFT JOIN staff_users s ON s.id = a.amended_by " +
            "WHERE a.encounter_id = :encounterId ORDER BY a.amended_at DESC",
    )
    fun observeAmendments(encounterId: String): Flow<List<AmendmentRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertDiagnosis(d: DiagnosisEntity)
    @Update suspend fun updateDiagnosis(d: DiagnosisEntity)

    @Query("SELECT * FROM diagnoses WHERE id = :id") suspend fun getDiagnosis(id: String): DiagnosisEntity?

    @Query("UPDATE diagnoses SET is_primary = 0 WHERE encounter_id = :encounterId")
    suspend fun clearPrimary(encounterId: String)

    @Query("SELECT * FROM diagnoses WHERE encounter_id = :encounterId ORDER BY entered_in_error, is_primary DESC, created_at")
    fun observeDiagnoses(encounterId: String): Flow<List<DiagnosisEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertVital(v: VitalSignEntity)
    @Update suspend fun updateVital(v: VitalSignEntity)

    @Query("SELECT * FROM vital_signs WHERE id = :id") suspend fun getVital(id: String): VitalSignEntity?
    @Query("SELECT * FROM vital_signs WHERE patient_id = :patientId AND entered_in_error = 0 ORDER BY measured_at")
    suspend fun validVitals(patientId: String): List<VitalSignEntity>

    @Query(
        "SELECT v.*, s.full_name AS by_name FROM vital_signs v LEFT JOIN staff_users s ON s.id = v.recorded_by " +
            "WHERE v.patient_id = :patientId AND v.entered_in_error = 0 ORDER BY v.measured_at DESC LIMIT 500",
    )
    fun observeVitals(patientId: String): Flow<List<VitalRow>>

    /** "TYPE:measuredAt" keys of this patient's vital signs, to skip readings that were already imported. */
    @Query("SELECT type || ':' || measured_at FROM vital_signs WHERE patient_id = :patientId")
    suspend fun vitalKeys(patientId: String): List<String>
}
