package com.medinest.professional.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.medinest.professional.core.database.entity.AiAnalysisEntity
import com.medinest.professional.core.database.entity.AiConversationEntity
import com.medinest.professional.core.database.entity.AiMessageEntity
import com.medinest.professional.core.database.entity.AnalysisRow
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AiDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertConversation(c: AiConversationEntity)
    @Query("SELECT * FROM ai_conversations WHERE id = :id") suspend fun conversation(id: String): AiConversationEntity?
    @Query("SELECT * FROM ai_conversations WHERE staff_id = :staffId ORDER BY created_at DESC LIMIT 100")
    fun observeConversations(staffId: String): Flow<List<AiConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertMessage(m: AiMessageEntity)
    @Query("SELECT * FROM ai_messages WHERE conversation_id = :id ORDER BY created_at") fun observeMessages(id: String): Flow<List<AiMessageEntity>>
    @Query("SELECT * FROM ai_messages WHERE conversation_id = :id ORDER BY created_at") suspend fun messages(id: String): List<AiMessageEntity>
    @Query("SELECT * FROM ai_messages WHERE id = :id") suspend fun message(id: String): AiMessageEntity?

    @Query("SELECT COALESCE(SUM(m.prompt_tokens), 0) FROM ai_messages m JOIN ai_conversations c ON c.id = m.conversation_id WHERE c.staff_id = :staffId")
    fun observePromptTokens(staffId: String): Flow<Long>
    @Query("SELECT COALESCE(SUM(m.completion_tokens), 0) FROM ai_messages m JOIN ai_conversations c ON c.id = m.conversation_id WHERE c.staff_id = :staffId")
    fun observeCompletionTokens(staffId: String): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertAnalysis(a: AiAnalysisEntity)
    @Update suspend fun updateAnalysis(a: AiAnalysisEntity)
    @Query("SELECT * FROM ai_analyses WHERE id = :id") suspend fun analysis(id: String): AiAnalysisEntity?
    @Query("SELECT a.*, s.full_name AS by_name FROM ai_analyses a LEFT JOIN staff_users s ON s.id = a.reviewed_by WHERE a.patient_id = :patientId ORDER BY a.created_at DESC")
    fun observeAnalyses(patientId: String): Flow<List<AnalysisRow>>
    @Query("SELECT a.*, s.full_name AS by_name FROM ai_analyses a LEFT JOIN staff_users s ON s.id = a.reviewed_by WHERE a.lab_report_id = :reportId ORDER BY a.created_at DESC")
    fun observeLabAnalyses(reportId: String): Flow<List<AnalysisRow>>
    /** Per-provider answers, tokens and reported cost for one account since [since] (AI settings usage card). */
    @Query(
        "SELECT COALESCE(m.provider, 'clinic_gateway') AS provider, COUNT(*) AS answers, " +
            "COALESCE(SUM(m.prompt_tokens), 0) AS promptTokens, COALESCE(SUM(m.completion_tokens), 0) AS completionTokens, SUM(m.cost) AS cost " +
            "FROM ai_messages m JOIN ai_conversations c ON c.id = m.conversation_id " +
            "WHERE m.role = 'ASSISTANT' AND m.created_at >= :since AND c.staff_id = :staffId GROUP BY COALESCE(m.provider, 'clinic_gateway')",
    )
    suspend fun usageByProvider(staffId: String, since: Long): List<com.medinest.professional.core.database.entity.ProviderUsageRow>

    @Query("SELECT COUNT(*) FROM ai_analyses WHERE lab_report_id = :reportId") suspend fun labAnalysisCount(reportId: String): Int
    @Query("SELECT COUNT(*) FROM ai_analyses WHERE document_id = :documentId") suspend fun documentAnalysisCount(documentId: String): Int

    // ----- Copilot work lists (verified or OCR-complete since [since], not yet analyzed) -----
    @Query("SELECT r.id FROM lab_reports r WHERE r.status = 'VERIFIED' AND r.verified_at >= :since AND NOT EXISTS (SELECT 1 FROM ai_analyses a WHERE a.lab_report_id = r.id) ORDER BY r.verified_at LIMIT :limit")
    suspend fun labReportsAwaitingAi(since: Long, limit: Int): List<String>
    @Query(
        "SELECT d.id FROM medical_documents d WHERE d.ocr_status = 'DONE' AND d.uploaded_at >= :since " +
            "AND NOT EXISTS (SELECT 1 FROM ai_analyses a WHERE a.document_id = d.id) AND NOT EXISTS (SELECT 1 FROM lab_reports r WHERE r.document_id = d.id) " +
            "ORDER BY d.uploaded_at LIMIT :limit",
    )
    suspend fun documentsAwaitingAi(since: Long, limit: Int): List<String>
    @Query(
        "SELECT DISTINCT patient_id FROM (SELECT patient_id, verified_at AS t FROM lab_reports WHERE status = 'VERIFIED' " +
            "UNION ALL SELECT patient_id, finalized_at AS t FROM clinical_encounters WHERE status = 'FINALIZED' " +
            "UNION ALL SELECT patient_id, recorded_at AS t FROM vital_signs WHERE entered_in_error = 0) WHERE t >= :since LIMIT :limit",
    )
    suspend fun patientsWithActivity(since: Long, limit: Int): List<String>
    @Query("SELECT COUNT(*) FROM ai_analyses WHERE created_at >= :since AND kind IN (:kinds)")
    fun observeAutoCount(since: Long, kinds: List<String>): Flow<Int>
    @Query("SELECT COUNT(*) FROM ai_analyses WHERE created_at >= :since AND kind IN (:kinds)")
    suspend fun autoCount(since: Long, kinds: List<String>): Int
    @Query("SELECT COUNT(*) FROM appointments WHERE status = 'SCHEDULED' AND start_utc >= :from AND start_utc < :to")
    suspend fun scheduledBetween(from: Long, to: Long): Int
    @Query("SELECT COUNT(*) FROM ai_analyses WHERE status = 'DRAFT'") suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM ai_analyses WHERE status = 'DRAFT'")
    fun observePendingCount(): Flow<Int>

    // Consent (table from Phase 3)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertConsent(c: ConsentRecordEntity)
    /** Latest decision for one provider. Records from before provider choice existed covered only the clinic gateway. */
    @Query(
        "SELECT * FROM consent_records WHERE patient_id = :patientId AND consent_type = :type " +
            "AND (provider_scope = :scope OR (provider_scope IS NULL AND :scope = 'clinic_gateway')) ORDER BY recorded_at DESC LIMIT 1",
    )
    suspend fun latestConsent(patientId: String, type: String, scope: String): ConsentRecordEntity?
    @Query(
        "SELECT * FROM consent_records WHERE patient_id = :patientId AND consent_type = :type " +
            "AND (provider_scope = :scope OR (provider_scope IS NULL AND :scope = 'clinic_gateway')) ORDER BY recorded_at DESC LIMIT 1",
    )
    fun observeLatestConsent(patientId: String, type: String, scope: String): Flow<ConsentRecordEntity?>
}
