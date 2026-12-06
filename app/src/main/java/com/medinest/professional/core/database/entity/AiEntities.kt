package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "ai_conversations",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["staff_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id"), Index("staff_id", "created_at")],
)
data class AiConversationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String?,
    @ColumnInfo(name = "staff_id") val staffId: String,
    val title: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Stored separately from clinical records; AI text never enters the patient record without clinician approval. */
@Entity(
    tableName = "ai_messages",
    foreignKeys = [ForeignKey(entity = AiConversationEntity::class, parentColumns = ["id"], childColumns = ["conversation_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("conversation_id", "created_at")],
)
data class AiMessageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val role: String,
    val content: String,
    val model: String?,
    @ColumnInfo(name = "prompt_tokens") val promptTokens: Int?,
    @ColumnInfo(name = "completion_tokens") val completionTokens: Int?,
    @ColumnInfo(name = "sources") val sources: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Which AI provider handled this turn (Phase C), so switching provider never mixes up a conversation's history. */
    @ColumnInfo(name = "provider") val provider: String? = null,
    /** Cost reported by the provider for this answer (OpenRouter usage accounting); null when not reported. */
    @ColumnInfo(name = "cost") val cost: Double? = null,
)

@Entity(
    tableName = "ai_analyses",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = AiMessageEntity::class, parentColumns = ["id"], childColumns = ["message_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id", "status"), Index("message_id"), Index("lab_report_id"), Index("document_id")],
)
data class AiAnalysisEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "message_id") val messageId: String?,
    val kind: String,
    val content: String,
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "reviewed_at") val reviewedAt: Long?,
    @ColumnInfo(name = "reviewed_by") val reviewedBy: String?,
    @ColumnInfo(name = "lab_report_id") val labReportId: String? = null,
    @ColumnInfo(name = "sources") val sources: String? = null,
    @ColumnInfo(name = "document_id") val documentId: String? = null,
)

data class AnalysisRow(@Embedded val a: AiAnalysisEntity, @ColumnInfo(name = "by_name") val byName: String?)

/** Cached public reference data (RxNorm, openFDA). Contains no patient information and is never joined to patient tables. */
@Entity(tableName = "reference_cache")
data class ReferenceCacheEntity(
    @PrimaryKey @ColumnInfo(name = "cache_key") val key: String,
    val source: String,
    val payload: String,
    @ColumnInfo(name = "retrieved_at") val retrievedAt: Long,
)

data class ProviderUsageRow(val provider: String, val answers: Int, val promptTokens: Long, val completionTokens: Long, val cost: Double?)
