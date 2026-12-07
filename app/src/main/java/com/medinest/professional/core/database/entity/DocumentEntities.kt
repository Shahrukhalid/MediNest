package com.medinest.professional.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Metadata only. The file itself lives encrypted in app-private storage at [storagePath]; [sha256] is the hash of the
 * original bytes so the preserved original can be verified at any time. Documents are never modified or hard-deleted.
 */
@Entity(
    tableName = "medical_documents",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = StaffUserEntity::class, parentColumns = ["id"], childColumns = ["uploaded_by"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id", "uploaded_at"), Index("uploaded_by"), Index("category"), Index("encounter_id")],
)
data class MedicalDocumentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    val title: String,
    val category: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "original_name") val originalName: String?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val sha256: String,
    @ColumnInfo(name = "storage_path") val storagePath: String,
    @ColumnInfo(name = "report_date") val reportDate: Long?,
    @ColumnInfo(name = "page_count") val pageCount: Int?,
    @ColumnInfo(name = "ocr_status") val ocrStatus: String,
    val notes: String?,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long,
    @ColumnInfo(name = "uploaded_by") val uploadedBy: String?,
    @ColumnInfo(name = "encounter_id") val encounterId: String? = null,
)

@Entity(
    tableName = "document_text",
    primaryKeys = ["document_id", "page"],
    foreignKeys = [ForeignKey(entity = MedicalDocumentEntity::class, parentColumns = ["id"], childColumns = ["document_id"], onDelete = ForeignKey.RESTRICT)],
)
data class DocumentTextEntity(
    @ColumnInfo(name = "document_id") val documentId: String,
    val page: Int,
    @ColumnInfo(name = "content") val text: String,
    val method: String,
    @ColumnInfo(name = "extracted_at") val extractedAt: Long,
)

@Entity(
    tableName = "document_annotations",
    foreignKeys = [ForeignKey(entity = MedicalDocumentEntity::class, parentColumns = ["id"], childColumns = ["document_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("document_id")],
)
data class DocumentAnnotationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "document_id") val documentId: String,
    val page: Int?,
    val note: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
)

@Entity(
    tableName = "lab_reports",
    foreignKeys = [
        ForeignKey(entity = PatientEntity::class, parentColumns = ["id"], childColumns = ["patient_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = MedicalDocumentEntity::class, parentColumns = ["id"], childColumns = ["document_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = EncounterEntity::class, parentColumns = ["id"], childColumns = ["encounter_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("patient_id", "report_date"), Index("document_id"), Index("encounter_id")],
)
data class LabReportEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "patient_id") val patientId: String,
    @ColumnInfo(name = "document_id") val documentId: String?,
    @ColumnInfo(name = "report_date") val reportDate: Long,
    @ColumnInfo(name = "lab_name") val labName: String?,
    val category: String,
    val status: String,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long?,
    @ColumnInfo(name = "verified_by") val verifiedBy: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String?,
    @ColumnInfo(name = "encounter_id") val encounterId: String? = null,
)

@Entity(
    tableName = "lab_results",
    foreignKeys = [ForeignKey(entity = LabReportEntity::class, parentColumns = ["id"], childColumns = ["report_id"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("report_id"), Index("test_name_normalized")],
)
data class LabResultEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "report_id") val reportId: String,
    val position: Int,
    @ColumnInfo(name = "test_name") val testName: String,
    @ColumnInfo(name = "test_name_normalized") val testNameNormalized: String,
    @ColumnInfo(name = "value_text") val valueText: String,
    @ColumnInfo(name = "value_num") val valueNum: Double?,
    val unit: String,
    @ColumnInfo(name = "ref_low") val refLow: Double?,
    @ColumnInfo(name = "ref_high") val refHigh: Double?,
    @ColumnInfo(name = "ref_text") val refText: String,
    @ColumnInfo(name = "lab_flag") val labFlag: String,
    val source: String,
    @ColumnInfo(name = "source_page") val sourcePage: Int?,
    @ColumnInfo(name = "raw_line") val rawLine: String?,
)

data class DocumentRow(@Embedded val d: MedicalDocumentEntity, @ColumnInfo(name = "by_name") val byName: String?)
data class AnnotationRow(@Embedded val a: DocumentAnnotationEntity, @ColumnInfo(name = "by_name") val byName: String?)
data class LabReportRow(@Embedded val r: LabReportEntity, @ColumnInfo(name = "by_name") val byName: String?)

/** A verified result from an earlier report, for comparisons. */
data class PreviousResultRow(@Embedded val res: LabResultEntity, @ColumnInfo(name = "report_date_prev") val reportDate: Long)

data class DocumentRef(
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "storage_path") val storagePath: String,
    @ColumnInfo(name = "sha256") val sha256: String,
)
