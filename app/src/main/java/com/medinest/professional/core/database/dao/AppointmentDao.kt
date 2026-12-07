package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.AppointmentEntity
import com.medinest.professional.core.database.entity.AppointmentRow
import kotlinx.coroutines.flow.Flow

private const val SELECT =
    "SELECT a.*, p.full_name AS patient_name, s.full_name AS practitioner_name FROM appointments a " +
        "LEFT JOIN patients p ON p.id = a.patient_id LEFT JOIN staff_users s ON s.id = a.practitioner_staff_id "

/**
 * Visibility: patient appointments follow patient access (non-admin doctors: own/granted patients or where they are the
 * practitioner); patient-less reminders are visible to their creator and practitioner only.
 */
private const val VISIBLE =
    "a.clinic_id = :clinicId AND (" +
        "(a.patient_id IS NOT NULL AND (:restrictTo IS NULL OR a.practitioner_staff_id = :restrictTo OR p.responsible_staff_id = :restrictTo " +
        "OR EXISTS (SELECT 1 FROM staff_patient_access x WHERE x.patient_id = a.patient_id AND x.staff_id = :restrictTo))) " +
        "OR (a.patient_id IS NULL AND (a.created_by = :me OR a.practitioner_staff_id = :me)))"

@Dao
interface AppointmentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(a: AppointmentEntity)
    @Update suspend fun update(a: AppointmentEntity)
    @Query("SELECT * FROM appointments WHERE id = :id") suspend fun get(id: String): AppointmentEntity?

    @Query("$SELECT WHERE a.id = :id") fun observe(id: String): Flow<AppointmentRow?>

    @Query("$SELECT WHERE $VISIBLE AND a.start_utc < :to AND a.end_utc > :from ORDER BY a.start_utc")
    fun observeRange(clinicId: String, from: Long, to: Long, restrictTo: String?, me: String): Flow<List<AppointmentRow>>

    @Query("$SELECT WHERE $VISIBLE AND a.patient_id = :patientId ORDER BY a.start_utc DESC")
    fun observeForPatient(clinicId: String, patientId: String, restrictTo: String?, me: String): Flow<List<AppointmentRow>>

    @Query(
        "$SELECT WHERE a.clinic_id = :clinicId AND a.practitioner_staff_id = :practitionerId AND a.status = 'SCHEDULED' " +
            "AND a.id != :excludeId AND a.start_utc < :end AND a.end_utc > :start",
    )
    suspend fun overlapping(clinicId: String, practitionerId: String, start: Long, end: Long, excludeId: String): List<AppointmentRow>

    /** Scheduled appointments whose reminder is still in the future, for rescheduling after clock/timezone changes. */
    @Query("SELECT * FROM appointments WHERE status = 'SCHEDULED' AND reminder_minutes IS NOT NULL AND start_utc > :now")
    suspend fun upcomingWithReminders(now: Long): List<AppointmentEntity>

    @Query("SELECT * FROM appointments WHERE clinic_id = :clinicId AND series_id = :seriesId AND status = 'SCHEDULED' ORDER BY start_utc")
    suspend fun scheduledInSeries(clinicId: String, seriesId: String): List<AppointmentEntity>
}
