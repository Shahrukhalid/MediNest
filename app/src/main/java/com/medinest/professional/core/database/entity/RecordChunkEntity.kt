package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A passage of a patient's own records, prepared for on-device search (Phase H). Stored in the encrypted database.
 * [vector] is the EmbeddingGemma vector (little-endian float32), or null when only keyword search is available.
 */
@Entity(tableName = "record_chunks", indices = [Index("patient_id")])
data class RecordChunkEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "source_kind") val sourceKind: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "source_label") val sourceLabel: String,
    @ColumnInfo(name = "source_date") val sourceDate: String?,
    val position: Int,
    val text: String,
    @ColumnInfo(name = "content_hash") val contentHash: String,
    val vector: ByteArray?,
    @ColumnInfo(name = "model_id") val modelId: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    override fun equals(other: Any?) = other is RecordChunkEntity && other.id == id && other.contentHash == contentHash && other.modelId == modelId
    override fun hashCode() = id.hashCode()
}
