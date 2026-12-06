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
    @Query("SELECT COUNT(*) FROM ai_analyses WHERE status = 'DRAFT'")
    fun observePendingCount(): Flow<Int>

    // Consent (table from Phase 3)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertConsent(c: ConsentRecordEntity)
    @Query("SELECT * FROM consent_records WHERE patient_id = :patientId AND consent_type = :type ORDER BY recorded_at DESC LIMIT 1")
    suspend fun latestConsent(patientId: String, type: String): ConsentRecordEntity?
    @Query("SELECT * FROM consent_records WHERE patient_id = :patientId AND consent_type = :type ORDER BY recorded_at DESC LIMIT 1")
    fun observeLatestConsent(patientId: String, type: String): Flow<ConsentRecordEntity?>
}
