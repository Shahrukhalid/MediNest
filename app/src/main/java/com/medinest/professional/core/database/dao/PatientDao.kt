package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import com.medinest.professional.core.database.entity.MedicalConditionEntity
import com.medinest.professional.core.database.entity.PatientAllergyEntity
import com.medinest.professional.core.database.entity.PatientContactEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PatientListRow
import com.medinest.professional.core.database.entity.StaffPatientAccessEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import com.medinest.professional.core.database.entity.TimelineRow
import kotlinx.coroutines.flow.Flow

@Dao
interface PatientDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(p: PatientEntity)
    @Update suspend fun update(p: PatientEntity)

    @Query("SELECT * FROM patients WHERE id = :id")
    suspend fun getById(id: String): PatientEntity?

    @Query("SELECT * FROM patients WHERE id = :id")
    fun observeById(id: String): Flow<PatientEntity?>

    @Query("SELECT COALESCE(MAX(patient_number), 0) FROM patients WHERE clinic_id = :clinicId")
    suspend fun maxNumber(clinicId: String): Long

    @Query(
        "SELECT * FROM patients WHERE clinic_id = :clinicId AND is_archived = 0 AND id != :excludeId AND " +
            "(date_of_birth = :dobEpochDay OR name_normalized = :name OR (:phoneDigits IS NOT NULL AND phone_digits = :phoneDigits))",
    )
    suspend fun duplicateCandidates(clinicId: String, name: String, dobEpochDay: Long, phoneDigits: String?, excludeId: String): List<PatientEntity>

    @RawQuery(observedEntities = [PatientEntity::class, PatientAllergyEntity::class, StaffPatientAccessEntity::class])
    fun observeList(query: SupportSQLiteQuery): Flow<List<PatientListRow>>

    @Query("SELECT COUNT(*) FROM patient_allergies WHERE patient_id = :patientId AND is_active = 1")
    suspend fun activeAllergyCount(patientId: String): Int

    // Access
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun grantAccess(a: StaffPatientAccessEntity)

    @Query("DELETE FROM staff_patient_access WHERE patient_id = :patientId AND staff_id = :staffId")
    suspend fun revokeAccess(patientId: String, staffId: String)

    @Query("SELECT s.* FROM staff_users s JOIN staff_patient_access a ON a.staff_id = s.id WHERE a.patient_id = :patientId ORDER BY s.full_name COLLATE NOCASE")
    fun observeGrantedStaff(patientId: String): Flow<List<StaffUserEntity>>

    @Query("SELECT * FROM patients WHERE clinic_id = :clinicId AND is_archived = 1 ORDER BY full_name COLLATE NOCASE")
    fun observeArchived(clinicId: String): Flow<List<PatientEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM staff_patient_access WHERE patient_id = :patientId AND staff_id = :staffId)")
    suspend fun hasAccessGrant(patientId: String, staffId: String): Boolean

    @Query("SELECT * FROM staff_users WHERE clinic_id = :clinicId AND role = 'DOCTOR' AND is_active = 1 ORDER BY full_name COLLATE NOCASE")
    fun observeActiveDoctors(clinicId: String): Flow<List<StaffUserEntity>>

    @Query("SELECT full_name FROM staff_users WHERE id = :id")
    suspend fun staffName(id: String): String?

    // Child records
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertContact(c: PatientContactEntity)
    @Update suspend fun updateContact(c: PatientContactEntity)

    @Query("SELECT * FROM patient_contacts WHERE patient_id = :patientId AND is_emergency = 1 ORDER BY created_at LIMIT 1")
    suspend fun emergencyContact(patientId: String): PatientContactEntity?

    @Query("SELECT substance FROM patient_allergies WHERE patient_id = :patientId")
    suspend fun allergySubstances(patientId: String): List<String>

    @Query("SELECT name FROM medical_conditions WHERE patient_id = :patientId")
    suspend fun conditionNames(patientId: String): List<String>

    @Query("SELECT id FROM patients WHERE lower(full_name) = lower(:name) AND date_of_birth = :dobEpochDay AND is_archived = 0 LIMIT 1")
    suspend fun findByNameAndBirth(name: String, dobEpochDay: Long): String?

    @Query("SELECT * FROM patient_contacts WHERE patient_id = :patientId AND is_emergency = 1 ORDER BY created_at LIMIT 1")
    fun observeEmergencyContact(patientId: String): kotlinx.coroutines.flow.Flow<PatientContactEntity?>

    @Query("SELECT * FROM patient_contacts WHERE patient_id = :patientId ORDER BY created_at")
    fun observeContacts(patientId: String): Flow<List<PatientContactEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAllergy(a: PatientAllergyEntity)
    @Update suspend fun updateAllergy(a: PatientAllergyEntity)

    @Query("SELECT * FROM patient_allergies WHERE id = :id") suspend fun getAllergy(id: String): PatientAllergyEntity?

    @Query("SELECT * FROM patient_allergies WHERE patient_id = :patientId AND is_active = 1 ORDER BY recorded_at DESC")
    fun observeActiveAllergies(patientId: String): Flow<List<PatientAllergyEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertCondition(c: MedicalConditionEntity)
    @Update suspend fun updateCondition(c: MedicalConditionEntity)

    @Query("SELECT * FROM patients WHERE clinic_id = :clinicId ORDER BY patient_number")
    suspend fun allForClinic(clinicId: String): List<PatientEntity>

    @Query("SELECT * FROM medical_conditions WHERE id = :id") suspend fun getCondition(id: String): MedicalConditionEntity?

    @Query("SELECT * FROM medical_conditions WHERE patient_id = :patientId ORDER BY status, recorded_at DESC")
    fun observeConditions(patientId: String): Flow<List<MedicalConditionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertConsent(c: ConsentRecordEntity)

    @Query("SELECT granted FROM consent_records WHERE patient_id = :patientId AND consent_type = :type ORDER BY recorded_at DESC, rowid DESC LIMIT 1")
    suspend fun latestConsent(patientId: String, type: String): Boolean?

    @Query("SELECT granted FROM consent_records WHERE patient_id = :patientId AND consent_type = :type ORDER BY recorded_at DESC, rowid DESC LIMIT 1")
    fun observeLatestConsent(patientId: String, type: String): Flow<Boolean?>

    @Query(
        "SELECT l.`action` AS act, l.occurred_at_epoch_ms AS occurred_at, s.full_name AS actor_name FROM audit_logs l " +
            "LEFT JOIN staff_users s ON s.id = l.actor_staff_id WHERE l.entity_type = 'patient' AND l.entity_id = :patientId " +
            "ORDER BY l.occurred_at_epoch_ms DESC LIMIT 200",
    )
    fun observeTimeline(patientId: String): Flow<List<TimelineRow>>
}

/** Builds the directory query with bound arguments only (no string-concatenated user input). */
object PatientQueries {
    fun list(
        clinicId: String,
        restrictToStaffId: String?,
        nameLike: String?,
        phoneLike: String?,
        number: Long?,
        sex: String?,
        bornAfterEpochDay: Long?,
        bornOnOrBeforeEpochDay: Long?,
        responsibleStaffId: String?,
        orderBy: String,
    ): SupportSQLiteQuery {
        val sql = StringBuilder(
            "SELECT p.*, (SELECT COUNT(*) FROM patient_allergies a WHERE a.patient_id = p.id AND a.is_active = 1) AS allergy_count " +
                "FROM patients p WHERE p.clinic_id = ? AND p.is_archived = 0",
        )
        val args = mutableListOf<Any>(clinicId)
        if (nameLike != null || phoneLike != null || number != null) {
            val parts = mutableListOf<String>()
            nameLike?.let { parts += "p.name_normalized LIKE ? ESCAPE '\\'"; args += it }
            phoneLike?.let { parts += "p.phone_digits LIKE ?"; args += it }
            number?.let { parts += "p.patient_number = ?"; args += it }
            sql.append(" AND (").append(parts.joinToString(" OR ")).append(")")
        }
        sex?.let { sql.append(" AND p.sex = ?"); args += it }
        bornAfterEpochDay?.let { sql.append(" AND p.date_of_birth > ?"); args += it }
        bornOnOrBeforeEpochDay?.let { sql.append(" AND p.date_of_birth <= ?"); args += it }
        responsibleStaffId?.let { sql.append(" AND p.responsible_staff_id = ?"); args += it }
        restrictToStaffId?.let {
            sql.append(" AND (p.responsible_staff_id = ? OR EXISTS (SELECT 1 FROM staff_patient_access x WHERE x.patient_id = p.id AND x.staff_id = ?))")
            args += it; args += it
        }
        sql.append(" ORDER BY ").append(
            when (orderBy) {
                "NEWEST" -> "p.registered_at DESC"
                "NUMBER" -> "p.patient_number ASC"
                else -> "p.name_normalized ASC"
            },
        )
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun escapeLike(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
