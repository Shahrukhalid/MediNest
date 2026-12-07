package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.ChronicCareTargetEntity
import com.medinest.professional.core.database.entity.ChronicMetricLogEntity
import com.medinest.professional.core.database.entity.ClinicVisitEntity
import com.medinest.professional.core.database.entity.FamilyCaregiverLinkEntity
import com.medinest.professional.core.database.entity.PreventiveItemEntity
import com.medinest.professional.core.database.entity.ReferralEntity
import com.medinest.professional.core.database.entity.RehabExerciseEntity
import com.medinest.professional.core.database.entity.RehabPlanEntity
import com.medinest.professional.core.database.entity.RehabSessionEntity
import kotlinx.coroutines.flow.Flow

data class ClinicVisitRow(
    @Embedded val v: ClinicVisitEntity,
    val patientName: String,
    val patientNumber: Long,
    val doctorName: String?,
)

data class PendingLabInboxRow(
    val reportId: String,
    val patientId: String,
    val patientName: String,
    val title: String,
    val reportDate: Long,
    val status: String,
)

@Dao
interface ClinicalProgramsDao {
    // Chronic Disease Management
    @Query("SELECT * FROM chronic_care_targets WHERE patient_id = :patientId ORDER BY active DESC, created_at DESC")
    fun observeTargets(patientId: String): Flow<List<ChronicCareTargetEntity>>

    @Query("SELECT * FROM chronic_care_targets WHERE id = :id")
    suspend fun getTarget(id: String): ChronicCareTargetEntity?

    @Insert suspend fun insertTarget(e: ChronicCareTargetEntity)
    @Update suspend fun updateTarget(e: ChronicCareTargetEntity)

    @Query("SELECT * FROM chronic_metric_logs WHERE patient_id = :patientId AND entered_in_error = 0 ORDER BY recorded_at DESC LIMIT 200")
    fun observeMetrics(patientId: String): Flow<List<ChronicMetricLogEntity>>

    @Query("SELECT * FROM chronic_metric_logs WHERE id = :id")
    suspend fun getMetric(id: String): ChronicMetricLogEntity?

    @Insert suspend fun insertMetric(e: ChronicMetricLogEntity)
    @Update suspend fun updateMetric(e: ChronicMetricLogEntity)

    // Preventive Care
    @Query("SELECT * FROM preventive_items WHERE patient_id = :patientId AND entered_in_error = 0 ORDER BY COALESCE(due_on_epoch_day, 999999999) ASC, created_at DESC")
    fun observePreventive(patientId: String): Flow<List<PreventiveItemEntity>>

    @Query("SELECT * FROM preventive_items WHERE id = :id")
    suspend fun getPreventive(id: String): PreventiveItemEntity?

    @Insert suspend fun insertPreventive(e: PreventiveItemEntity)
    @Update suspend fun updatePreventive(e: PreventiveItemEntity)

    // Family & Caregivers
    @Query("SELECT * FROM family_caregiver_links WHERE patient_id = :patientId ORDER BY active DESC, created_at DESC")
    fun observeCaregivers(patientId: String): Flow<List<FamilyCaregiverLinkEntity>>

    @Query("SELECT * FROM family_caregiver_links WHERE related_patient_id = :patientId AND active = 1 ORDER BY created_at DESC")
    fun observeLinkedDependents(patientId: String): Flow<List<FamilyCaregiverLinkEntity>>

    @Query("SELECT * FROM family_caregiver_links WHERE id = :id")
    suspend fun getCaregiver(id: String): FamilyCaregiverLinkEntity?

    @Insert suspend fun insertCaregiver(e: FamilyCaregiverLinkEntity)
    @Update suspend fun updateCaregiver(e: FamilyCaregiverLinkEntity)

    // Referrals
    @Query("SELECT * FROM referrals WHERE patient_id = :patientId ORDER BY created_at DESC")
    fun observeReferrals(patientId: String): Flow<List<ReferralEntity>>

    @Query("SELECT * FROM referrals WHERE id = :id")
    suspend fun getReferral(id: String): ReferralEntity?

    @Insert suspend fun insertReferral(e: ReferralEntity)
    @Update suspend fun updateReferral(e: ReferralEntity)

    // Clinic Workflow (Check-in, Waiting Queue, Triage, Lab Review Inbox, Discharge)
    @Query(
        "SELECT cv.*, p.full_name AS patientName, p.patient_number AS patientNumber, s.full_name AS doctorName " +
            "FROM clinic_visits cv JOIN patients p ON p.id = cv.patient_id " +
            "LEFT JOIN staff_users s ON s.id = cv.assigned_doctor_id " +
            "WHERE cv.stage != 'DISCHARGED' ORDER BY CASE cv.triage_acuity WHEN 'RESUSCITATION' THEN 0 WHEN 'EMERGENT' THEN 1 WHEN 'URGENT' THEN 2 WHEN 'LESS_URGENT' THEN 3 ELSE 4 END ASC, cv.checked_in_at ASC",
    )
    fun observeActiveQueue(): Flow<List<ClinicVisitRow>>

    @Query(
        "SELECT cv.*, p.full_name AS patientName, p.patient_number AS patientNumber, s.full_name AS doctorName " +
            "FROM clinic_visits cv JOIN patients p ON p.id = cv.patient_id " +
            "LEFT JOIN staff_users s ON s.id = cv.assigned_doctor_id " +
            "WHERE cv.stage = 'DISCHARGED' ORDER BY COALESCE(cv.discharged_at, cv.checked_in_at) DESC LIMIT 40",
    )
    fun observeRecentDischarges(): Flow<List<ClinicVisitRow>>

    @Query(
        "SELECT cv.*, p.full_name AS patientName, p.patient_number AS patientNumber, s.full_name AS doctorName " +
            "FROM clinic_visits cv JOIN patients p ON p.id = cv.patient_id " +
            "LEFT JOIN staff_users s ON s.id = cv.assigned_doctor_id " +
            "WHERE cv.patient_id = :patientId ORDER BY cv.checked_in_at DESC LIMIT 20",
    )
    fun observeVisitsForPatient(patientId: String): Flow<List<ClinicVisitRow>>

    @Query(
        "SELECT lr.id AS reportId, lr.patient_id AS patientId, p.full_name AS patientName, COALESCE(lr.lab_name, lr.category) AS title, lr.report_date AS reportDate, lr.status AS status " +
            "FROM lab_reports lr JOIN patients p ON p.id = lr.patient_id WHERE lr.status IN ('DRAFT', 'REVIEW') ORDER BY lr.report_date DESC LIMIT 30",
    )
    fun observePendingLabReviews(): Flow<List<PendingLabInboxRow>>

    @Query("SELECT * FROM clinic_visits WHERE id = :id")
    suspend fun getVisit(id: String): ClinicVisitEntity?

    @Insert suspend fun insertVisit(e: ClinicVisitEntity)
    @Update suspend fun updateVisit(e: ClinicVisitEntity)

    // Rehabilitation
    @Query("SELECT * FROM rehab_plans WHERE patient_id = :patientId ORDER BY created_at DESC")
    fun observeRehabPlans(patientId: String): Flow<List<RehabPlanEntity>>

    @Query("SELECT * FROM rehab_plans WHERE id = :id")
    suspend fun getRehabPlan(id: String): RehabPlanEntity?

    @Insert suspend fun insertRehabPlan(e: RehabPlanEntity)
    @Update suspend fun updateRehabPlan(e: RehabPlanEntity)

    @Query("SELECT * FROM rehab_exercises WHERE plan_id = :planId ORDER BY sort_order ASC")
    fun observeExercises(planId: String): Flow<List<RehabExerciseEntity>>

    @Insert suspend fun insertExercise(e: RehabExerciseEntity)

    @Query("DELETE FROM rehab_exercises WHERE id = :id")
    suspend fun deleteExercise(id: String)

    @Query("SELECT * FROM rehab_sessions WHERE patient_id = :patientId AND entered_in_error = 0 ORDER BY session_at DESC LIMIT 100")
    fun observeRehabSessions(patientId: String): Flow<List<RehabSessionEntity>>

    @Query("SELECT * FROM rehab_sessions WHERE id = :id")
    suspend fun getRehabSession(id: String): RehabSessionEntity?

    @Insert suspend fun insertRehabSession(e: RehabSessionEntity)
    @Update suspend fun updateRehabSession(e: RehabSessionEntity)
}
