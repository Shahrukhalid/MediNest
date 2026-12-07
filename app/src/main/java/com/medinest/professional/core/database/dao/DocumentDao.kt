package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.AnnotationRow
import com.medinest.professional.core.database.entity.DocumentAnnotationEntity
import com.medinest.professional.core.database.entity.DocumentRow
import com.medinest.professional.core.database.entity.DocumentTextEntity
import com.medinest.professional.core.database.entity.LabReportEntity
import com.medinest.professional.core.database.entity.LabReportRow
import com.medinest.professional.core.database.entity.LabResultEntity
import com.medinest.professional.core.database.entity.MedicalDocumentEntity
import com.medinest.professional.core.database.entity.PreviousResultRow
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(d: MedicalDocumentEntity)
    @Update suspend fun update(d: MedicalDocumentEntity)
    @Query("SELECT * FROM medical_documents WHERE id = :id") suspend fun get(id: String): MedicalDocumentEntity?

    @Query(
        "SELECT d.*, s.full_name AS by_name FROM medical_documents d LEFT JOIN staff_users s ON s.id = d.uploaded_by " +
            "WHERE d.patient_id = :patientId AND d.is_archived = 0 AND (:category IS NULL OR d.category = :category) " +
            "AND (:like IS NULL OR d.title LIKE :like ESCAPE '\\' OR d.id IN (SELECT t.document_id FROM document_text t WHERE t.content LIKE :like ESCAPE '\\')) " +
            "ORDER BY COALESCE(d.report_date * 86400000, d.uploaded_at) DESC",
    )
    fun observeForPatient(patientId: String, category: String?, like: String?): Flow<List<DocumentRow>>

    @Query("SELECT d.*, s.full_name AS by_name FROM medical_documents d LEFT JOIN staff_users s ON s.id = d.uploaded_by WHERE d.id = :id")
    fun observe(id: String): Flow<DocumentRow?>

    @Query(
        "SELECT d.*, s.full_name AS by_name FROM medical_documents d LEFT JOIN staff_users s ON s.id = d.uploaded_by " +
            "WHERE d.encounter_id = :encounterId AND d.is_archived = 0 ORDER BY COALESCE(d.report_date * 86400000, d.uploaded_at) DESC",
    )
    fun observeForEncounter(encounterId: String): Flow<List<DocumentRow>>

    @Query("SELECT patient_id FROM clinical_encounters WHERE id = :encounterId")
    suspend fun encounterPatientId(encounterId: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertText(t: DocumentTextEntity)
    @Query("SELECT * FROM document_text WHERE document_id = :id ORDER BY page") suspend fun text(id: String): List<DocumentTextEntity>
    @Query("SELECT * FROM document_text WHERE document_id = :id ORDER BY page") fun observeText(id: String): Flow<List<DocumentTextEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAnnotation(a: DocumentAnnotationEntity)

    @Query(
        "SELECT a.*, s.full_name AS by_name FROM document_annotations a LEFT JOIN staff_users s ON s.id = a.created_by " +
            "WHERE a.document_id = :id ORDER BY a.created_at DESC",
    )
    fun observeAnnotations(id: String): Flow<List<AnnotationRow>>

    // Lab reports
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertReport(r: LabReportEntity)
    @Update suspend fun updateReport(r: LabReportEntity)
    @Query("SELECT * FROM lab_reports WHERE id = :id") suspend fun getReport(id: String): LabReportEntity?

    @Query("SELECT r.*, s.full_name AS by_name FROM lab_reports r LEFT JOIN staff_users s ON s.id = r.verified_by WHERE r.id = :id")
    fun observeReport(id: String): Flow<LabReportRow?>

    @Query(
        "SELECT r.*, s.full_name AS by_name FROM lab_reports r LEFT JOIN staff_users s ON s.id = r.verified_by " +
            "WHERE r.patient_id = :patientId ORDER BY r.report_date DESC, r.created_at DESC",
    )
    fun observeReports(patientId: String): Flow<List<LabReportRow>>

    @Query(
        "SELECT r.*, s.full_name AS by_name FROM lab_reports r LEFT JOIN staff_users s ON s.id = r.verified_by " +
            "WHERE r.encounter_id = :encounterId ORDER BY r.report_date DESC, r.created_at DESC",
    )
    fun observeReportsForEncounter(encounterId: String): Flow<List<LabReportRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertResult(r: LabResultEntity)
    @Query("DELETE FROM lab_results WHERE report_id = :reportId") suspend fun deleteDraftResults(reportId: String)
    @Query("SELECT * FROM lab_results WHERE report_id = :reportId ORDER BY position") suspend fun results(reportId: String): List<LabResultEntity>
    @Query("SELECT * FROM lab_results WHERE report_id = :reportId ORDER BY position") fun observeResults(reportId: String): Flow<List<LabResultEntity>>

    @Query("SELECT id, storage_path, sha256 FROM medical_documents")
    suspend fun backupRefs(): List<com.medinest.professional.core.database.entity.DocumentRef>

    /** All verified results of a patient, oldest report first (FHIR export). */
    @Query(
        "SELECT x.*, r.report_date AS report_date_prev FROM lab_results x JOIN lab_reports r ON r.id = x.report_id " +
            "WHERE r.patient_id = :patientId AND r.status = 'VERIFIED' ORDER BY r.report_date, x.position",
    )
    suspend fun verifiedResults(patientId: String): List<PreviousResultRow>

    /** Latest verified result per test from reports dated before [beforeEpochDay]. */
    @Query(
        "SELECT x.*, r.report_date AS report_date_prev FROM lab_results x JOIN lab_reports r ON r.id = x.report_id " +
            "WHERE r.patient_id = :patientId AND r.status = 'VERIFIED' AND r.id != :excludeReportId AND r.report_date <= :beforeEpochDay " +
            "ORDER BY r.report_date DESC, r.created_at DESC",
    )
    suspend fun previousVerified(patientId: String, excludeReportId: String, beforeEpochDay: Long): List<PreviousResultRow>
}
