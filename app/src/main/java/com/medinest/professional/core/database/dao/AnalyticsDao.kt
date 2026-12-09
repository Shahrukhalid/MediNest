package com.medinest.professional.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query

data class VitalPointRow(@ColumnInfo(name = "t") val t: Long, @ColumnInfo(name = "v") val v: Double, @ColumnInfo(name = "v2") val v2: Double?)
data class DayValueRow(@ColumnInfo(name = "d") val day: Long, @ColumnInfo(name = "v") val v: Double)
data class LabPointRow(
    @ColumnInfo(name = "d") val day: Long,
    @ColumnInfo(name = "v") val v: Double,
    @ColumnInfo(name = "unit") val unit: String,
    @ColumnInfo(name = "lo") val lo: Double?,
    @ColumnInfo(name = "hi") val hi: Double?,
)
data class SpanRow(@ColumnInfo(name = "s") val start: Long, @ColumnInfo(name = "e") val end: Long)
data class StatusTimeRow(@ColumnInfo(name = "t") val t: Long, @ColumnInfo(name = "status") val status: String)
data class MedSpanRow(
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "started_on") val startedOn: Long?,
    @ColumnInfo(name = "stopped_on") val stoppedOn: Long?,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
)
data class DemoRow(@ColumnInfo(name = "dob") val dob: Long, @ColumnInfo(name = "sex") val sex: String)

/** Same patient-access rule as the directory: non-admin doctors see own and granted patients only. */
private const val ACCESS =
    "(:restrictTo IS NULL OR p.responsible_staff_id = :restrictTo OR EXISTS " +
        "(SELECT 1 FROM staff_patient_access x WHERE x.patient_id = p.id AND x.staff_id = :restrictTo))"

/** Read-only queries feeding the analytics engine. Raw rows only; all aggregation happens in Kotlin. */
@Dao
interface AnalyticsDao {
    // ----- Patient level -----
    @Query("SELECT measured_at AS t, `value` AS v, value2 AS v2 FROM vital_signs WHERE patient_id = :p AND type = :type AND entered_in_error = 0 ORDER BY measured_at")
    suspend fun vitals(p: String, type: String): List<VitalPointRow>

    @Query("SELECT measured_on AS d, weight_kg AS v FROM growth_measurements WHERE patient_id = :p AND weight_kg IS NOT NULL AND entered_in_error = 0 ORDER BY measured_on")
    suspend fun growthWeights(p: String): List<DayValueRow>

    @Query(
        "SELECT DISTINCT r.test_name FROM lab_results r JOIN lab_reports rep ON rep.id = r.report_id " +
            "WHERE rep.patient_id = :p AND rep.status = 'VERIFIED' AND r.value_num IS NOT NULL ORDER BY r.test_name COLLATE NOCASE",
    )
    suspend fun labTestNames(p: String): List<String>

    @Query(
        "SELECT rep.report_date AS d, r.value_num AS v, r.unit AS unit, r.ref_low AS lo, r.ref_high AS hi FROM lab_results r " +
            "JOIN lab_reports rep ON rep.id = r.report_id WHERE rep.patient_id = :p AND rep.status = 'VERIFIED' " +
            "AND r.test_name_normalized = :normalized AND r.value_num IS NOT NULL ORDER BY rep.report_date",
    )
    suspend fun labSeries(p: String, normalized: String): List<LabPointRow>

    @Query("SELECT fed_at FROM feeding_logs WHERE patient_id = :p AND entered_in_error = 0")
    suspend fun feedingTimes(p: String): List<Long>

    @Query("SELECT start_at AS s, end_at AS e FROM sleep_logs WHERE patient_id = :p AND entered_in_error = 0")
    suspend fun sleepSpans(p: String): List<SpanRow>

    @Query("SELECT medicine_name AS name, started_on, stopped_on, status, recorded_at FROM patient_medications WHERE patient_id = :p ORDER BY COALESCE(started_on, recorded_at / 86400000)")
    suspend fun medicationSpans(p: String): List<MedSpanRow>

    @Query("SELECT encounter_at FROM clinical_encounters WHERE patient_id = :p AND status = 'FINALIZED'")
    suspend fun patientVisitTimes(p: String): List<Long>

    @Query("SELECT logged_at AS t, amount_ml AS v, NULL AS v2 FROM hydration_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at")
    suspend fun hydrationSeries(p: String): List<VitalPointRow>

    @Query("SELECT recorded_at AS t, value_num AS v, value2_num AS v2 FROM chronic_metric_logs WHERE patient_id = :p AND metric_name = :metric AND entered_in_error = 0 ORDER BY recorded_at")
    suspend fun chronicSeries(p: String, metric: String): List<VitalPointRow>

    @Query("SELECT occurred_at AS t, CAST(severity AS REAL) AS v, NULL AS v2 FROM symptom_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY occurred_at")
    suspend fun symptomSeveritySeries(p: String): List<VitalPointRow>

    @Query("SELECT logged_at AS t, CAST(duration_min AS REAL) AS v, NULL AS v2 FROM physical_activity_logs WHERE patient_id = :p AND entered_in_error = 0 ORDER BY logged_at")
    suspend fun physicalActivitySeries(p: String): List<VitalPointRow>

    @Query("SELECT logged_at AS t, CAST(mood_score AS REAL) AS v, CAST(stress_level AS REAL) AS v2 FROM mental_wellness_logs WHERE patient_id = :p AND entered_in_error = 0 AND (:includePrivate = 1 OR is_private = 0) ORDER BY logged_at")
    suspend fun wellnessSeries(p: String, includePrivate: Boolean = true): List<VitalPointRow>

    // ----- Clinic level (scoped by patient access) -----
    @Query(
        "SELECT e.encounter_at FROM clinical_encounters e JOIN patients p ON p.id = e.patient_id " +
            "WHERE e.clinic_id = :clinicId AND e.status = 'FINALIZED' AND e.encounter_at >= :from AND $ACCESS",
    )
    suspend fun consultationTimes(clinicId: String, from: Long, restrictTo: String?): List<Long>

    @Query("SELECT p.registered_at FROM patients p WHERE p.clinic_id = :clinicId AND p.is_archived = 0 AND p.registered_at >= :from AND $ACCESS")
    suspend fun registrationTimes(clinicId: String, from: Long, restrictTo: String?): List<Long>

    @Query(
        "SELECT a.start_utc AS t, a.status AS status FROM appointments a JOIN patients p ON p.id = a.patient_id " +
            "WHERE a.clinic_id = :clinicId AND a.start_utc >= :from AND a.start_utc < :to AND $ACCESS",
    )
    suspend fun appointmentStatuses(clinicId: String, from: Long, to: Long, restrictTo: String?): List<StatusTimeRow>

    @Query(
        "SELECT rx.issued_at FROM prescriptions rx JOIN patients p ON p.id = rx.patient_id " +
            "WHERE rx.clinic_id = :clinicId AND rx.status = 'ISSUED' AND rx.issued_at >= :from AND $ACCESS",
    )
    suspend fun prescriptionTimes(clinicId: String, from: Long, restrictTo: String?): List<Long>

    @Query(
        "SELECT d.description FROM diagnoses d JOIN clinical_encounters e ON e.id = d.encounter_id JOIN patients p ON p.id = d.patient_id " +
            "WHERE e.clinic_id = :clinicId AND d.entered_in_error = 0 AND e.status = 'FINALIZED' AND e.encounter_at >= :from AND $ACCESS",
    )
    suspend fun diagnosisDescriptions(clinicId: String, from: Long, restrictTo: String?): List<String>

    @Query("SELECT p.date_of_birth AS dob, p.sex AS sex FROM patients p WHERE p.clinic_id = :clinicId AND p.is_archived = 0 AND $ACCESS")
    suspend fun demographics(clinicId: String, restrictTo: String?): List<DemoRow>
}
