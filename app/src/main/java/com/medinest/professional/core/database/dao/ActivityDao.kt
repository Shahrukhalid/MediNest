package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.medinest.professional.core.database.entity.ActivityRow
import com.medinest.professional.core.database.entity.MedicationDoseLogEntity
import com.medinest.professional.core.database.entity.MedicationReminderEntity
import com.medinest.professional.core.database.entity.PatientAlertPrefsEntity
import kotlinx.coroutines.flow.Flow

private const val FEED = """
    SELECT 'CONSULT' AS kind, id AS ref_id, patient_id, chief_complaint AS title, status AS detail, encounter_at AS at FROM clinical_encounters WHERE patient_id IN (:ids)
    UNION ALL SELECT 'VITAL', id, patient_id, type, NULL, measured_at FROM vital_signs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'MEDICINE', id, patient_id, medicine_name, status, recorded_at FROM patient_medications WHERE patient_id IN (:ids)
    UNION ALL SELECT 'DOSE', d.id, d.patient_id, m.medicine_name, d.outcome, d.recorded_at FROM medication_dose_logs d JOIN patient_medications m ON m.id = d.patient_medication_id WHERE d.patient_id IN (:ids)
    UNION ALL SELECT 'LAB', id, patient_id, category, status, created_at FROM lab_reports WHERE patient_id IN (:ids)
    UNION ALL SELECT 'DOCUMENT', id, patient_id, title, category, uploaded_at FROM medical_documents WHERE patient_id IN (:ids) AND is_archived = 0
    UNION ALL SELECT 'AI', id, patient_id, kind, status, created_at FROM ai_analyses WHERE patient_id IN (:ids)
    UNION ALL SELECT 'APPOINTMENT', id, patient_id, title, status, start_utc FROM appointments WHERE patient_id IN (:ids)
    UNION ALL SELECT 'FEED', id, patient_id, feed_type, CASE WHEN feed_type = 'SOLIDS' AND food_item IS NOT NULL AND TRIM(food_item) != '' THEN food_item ELSE CAST(quantity_ml AS TEXT) END, fed_at FROM feeding_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'SLEEP', id, patient_id, sleep_kind, CAST((end_at - start_at) / 60000 AS TEXT), start_at FROM sleep_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'DIGESTION', id, patient_id, event_kind, NULL, occurred_at FROM digestion_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'VACCINE', id, patient_id, vaccine_name, status, recorded_at FROM vaccinations WHERE patient_id IN (:ids)
    UNION ALL SELECT 'GROWTH', id, patient_id, 'growth', NULL, recorded_at FROM growth_measurements WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'NUTRITION', id, patient_id, meal_type, food_items, logged_at FROM nutrition_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'HYDRATION', id, patient_id, fluid_type, CAST(amount_ml AS TEXT), logged_at FROM hydration_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'SYMPTOM', id, patient_id, symptom_type, severity_label, occurred_at FROM symptom_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'PHYSICAL_ACTIVITY', id, patient_id, activity_name, CAST(duration_min AS TEXT), logged_at FROM physical_activity_logs WHERE patient_id IN (:ids) AND entered_in_error = 0
    UNION ALL SELECT 'CARE_PLAN', id, patient_id, title, status, updated_at FROM care_plans WHERE patient_id IN (:ids)
"""

@Dao
interface ActivityDao {
    /** Everything recorded for these patients, newest first. Callers pass only patients the user may open. */
    @Query("SELECT * FROM ($FEED) ORDER BY at DESC LIMIT :limit")
    fun observeFeed(ids: List<String>, limit: Int): Flow<List<ActivityRow>>

    @Query("SELECT * FROM ($FEED) WHERE at >= :from AND at < :to ORDER BY at")
    suspend fun feedBetween(ids: List<String>, from: Long, to: Long): List<ActivityRow>

    @Query("SELECT type, `value`, value2, unit, measured_at FROM vital_signs WHERE patient_id = :p AND entered_in_error = 0 AND measured_at >= :from AND measured_at < :to ORDER BY measured_at")
    suspend fun vitalsBetween(p: String, from: Long, to: Long): List<VitalReadingRow>

    @Query("SELECT status, COUNT(*) AS n FROM appointments WHERE clinic_id = :clinicId AND start_utc >= :from AND start_utc < :to GROUP BY status")
    suspend fun appointmentsByStatus(clinicId: String, from: Long, to: Long): List<StatusCount>

    @Query("SELECT COUNT(*) FROM patients WHERE clinic_id = :clinicId AND registered_at >= :from AND registered_at < :to")
    suspend fun newPatients(clinicId: String, from: Long, to: Long): Int

    @Query("SELECT * FROM medication_reminders WHERE patient_id = :patientId AND active = 1")
    suspend fun activeRemindersFor(patientId: String): List<MedicationReminderEntity>

    @Query("SELECT * FROM medication_dose_logs WHERE patient_id = :patientId AND scheduled_at >= :from AND scheduled_at < :to")
    suspend fun dosesBetween(patientId: String, from: Long, to: Long): List<MedicationDoseLogEntity>

    @Query("SELECT * FROM medication_reminders WHERE patient_id = :patientId")
    fun observeReminders(patientId: String): Flow<List<MedicationReminderEntity>>

    @Query("SELECT * FROM medication_reminders WHERE id = :id") suspend fun reminder(id: String): MedicationReminderEntity?
    @Query("SELECT * FROM medication_reminders WHERE active = 1") suspend fun activeReminders(): List<MedicationReminderEntity>
    @Query("SELECT id FROM medication_reminders WHERE patient_medication_id = :medicationId AND active = 1")
    suspend fun activeReminderIdsForMedication(medicationId: String): List<String>
    @Query("UPDATE medication_reminders SET active = 0 WHERE patient_medication_id = :medicationId AND active = 1")
    suspend fun deactivateRemindersForMedication(medicationId: String)
    @Query("SELECT * FROM medication_dose_logs WHERE outcome = 'SNOOZED' AND snoozed_until IS NOT NULL AND snoozed_until > :now")
    suspend fun pendingSnoozes(now: Long): List<MedicationDoseLogEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReminder(r: MedicationReminderEntity)

    @Query("SELECT * FROM medication_dose_logs WHERE patient_id = :patientId AND scheduled_at >= :from")
    fun observeDoses(patientId: String, from: Long): Flow<List<MedicationDoseLogEntity>>
    @Query("SELECT * FROM medication_dose_logs WHERE patient_id = :patientId ORDER BY scheduled_at DESC LIMIT 500")
    fun observeAllDoses(patientId: String): Flow<List<MedicationDoseLogEntity>>
    @Query("SELECT * FROM medication_dose_logs WHERE reminder_id = :reminderId AND scheduled_at = :at LIMIT 1")
    suspend fun findDose(reminderId: String, at: Long): MedicationDoseLogEntity?
    @Query("SELECT COUNT(*) FROM medication_dose_logs WHERE reminder_id = :reminderId AND scheduled_at = :at")
    suspend fun doseCount(reminderId: String, at: Long): Int
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertDose(d: MedicationDoseLogEntity)
    @androidx.room.Update suspend fun updateDose(d: MedicationDoseLogEntity)

    @Query("SELECT * FROM patient_alert_prefs WHERE patient_id = :patientId") fun observePrefs(patientId: String): Flow<PatientAlertPrefsEntity?>
    @Query("SELECT * FROM patient_alert_prefs WHERE patient_id = :patientId") suspend fun prefs(patientId: String): PatientAlertPrefsEntity?
    @Query("SELECT * FROM patient_alert_prefs WHERE muted = 0") suspend fun activePrefs(): List<PatientAlertPrefsEntity>
    @Query("SELECT patient_id FROM patient_alert_prefs") suspend fun allPrefsPatientIds(): List<String>
    @Upsert suspend fun upsertPrefs(p: PatientAlertPrefsEntity)

    @Query(
        "SELECT (SELECT COUNT(*) FROM lab_reports WHERE patient_id = :p AND created_at > :since) + " +
            "(SELECT COUNT(*) FROM medical_documents WHERE patient_id = :p AND uploaded_at > :since AND is_archived = 0) + " +
            "(SELECT COUNT(*) FROM ai_analyses WHERE patient_id = :p AND created_at > :since AND status = 'DRAFT')",
    )
    suspend fun newReportsSince(p: String, since: Long): Int

    @Query("SELECT id, fed_at FROM feeding_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY fed_at DESC LIMIT 1")
    suspend fun lastFeed(p: String): LastFeed?
}

data class VitalReadingRow(val type: String, val value: Double, val value2: Double?, val unit: String, @androidx.room.ColumnInfo(name = "measured_at") val measuredAt: Long)
data class StatusCount(val status: String, val n: Int)
data class LastFeed(val id: String, @androidx.room.ColumnInfo(name = "fed_at") val fedAt: Long)
