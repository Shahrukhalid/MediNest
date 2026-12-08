package com.medinest.professional.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.AuditLogEntity
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.PediatricDao
import com.medinest.professional.core.database.dao.AppointmentDao
import com.medinest.professional.core.database.dao.AnalyticsDao
import com.medinest.professional.core.database.dao.AiDao
import com.medinest.professional.core.database.entity.AiAnalysisEntity
import com.medinest.professional.core.database.entity.AiConversationEntity
import com.medinest.professional.core.database.entity.AiMessageEntity
import com.medinest.professional.core.database.entity.AppointmentEntity
import com.medinest.professional.core.database.entity.DigestionLogEntity
import com.medinest.professional.core.database.entity.FeedingLogEntity
import com.medinest.professional.core.database.entity.GrowthMeasurementEntity
import com.medinest.professional.core.database.entity.MilestoneEntity
import com.medinest.professional.core.database.entity.SleepLogEntity
import com.medinest.professional.core.database.entity.VaccinationEntity
import com.medinest.professional.core.database.entity.DocumentAnnotationEntity
import com.medinest.professional.core.database.entity.DocumentTextEntity
import com.medinest.professional.core.database.entity.LabReportEntity
import com.medinest.professional.core.database.entity.LabResultEntity
import com.medinest.professional.core.database.entity.MedicalDocumentEntity
import com.medinest.professional.core.database.entity.MedicationEntity
import com.medinest.professional.core.database.entity.PatientMedicationEntity
import com.medinest.professional.core.database.entity.PrescriptionEntity
import com.medinest.professional.core.database.entity.PrescriptionItemEntity
import com.medinest.professional.core.database.entity.DiagnosisEntity
import com.medinest.professional.core.database.entity.EncounterAmendmentEntity
import com.medinest.professional.core.database.entity.EncounterEntity
import com.medinest.professional.core.database.entity.VitalSignEntity
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import com.medinest.professional.core.database.entity.MedicalConditionEntity
import com.medinest.professional.core.database.entity.PatientAllergyEntity
import com.medinest.professional.core.database.entity.PatientContactEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.StaffPatientAccessEntity

/**
 * Room is the single source of truth (spec Part 19).
 * v1: audit log. v2: clinics, staff. v3: patients. v4: consultations, vitals. v5: prescriptions. v6: documents, labs. v7: pediatrics. v8: appointments. v9: AI. v10: AI lab explanations, reference cache. v11: patient photos. v12: AI document summaries. v13: audit hash chain, provider-scoped consent. v14: provider per AI message. v15: AI cost per answer; clinical entities are added phase by phase with
 * explicit migrations (see docs/DATABASE_SCHEMA.md). Encryption at rest is added in Phase 12.
 */
@Database(
    entities = [
        AuditLogEntity::class, ClinicEntity::class, StaffUserEntity::class,
        PatientEntity::class, PatientContactEntity::class, PatientAllergyEntity::class,
        MedicalConditionEntity::class, StaffPatientAccessEntity::class, ConsentRecordEntity::class,
        EncounterEntity::class, EncounterAmendmentEntity::class, DiagnosisEntity::class, VitalSignEntity::class,
        MedicationEntity::class, PrescriptionEntity::class, PrescriptionItemEntity::class, PatientMedicationEntity::class,
        MedicalDocumentEntity::class, DocumentTextEntity::class, DocumentAnnotationEntity::class, LabReportEntity::class, LabResultEntity::class,
        FeedingLogEntity::class, SleepLogEntity::class, GrowthMeasurementEntity::class, DigestionLogEntity::class,
        VaccinationEntity::class, MilestoneEntity::class, AppointmentEntity::class,
        AiConversationEntity::class, AiMessageEntity::class, AiAnalysisEntity::class,
        com.medinest.professional.core.database.entity.ReferenceCacheEntity::class,
        com.medinest.professional.core.database.entity.RecordChunkEntity::class,
        com.medinest.professional.core.database.entity.MedicationReminderEntity::class,
        com.medinest.professional.core.database.entity.MedicationDoseLogEntity::class,
        com.medinest.professional.core.database.entity.PatientAlertPrefsEntity::class,
        com.medinest.professional.core.database.entity.ActiveSleepTimerEntity::class,
        com.medinest.professional.core.database.entity.NutritionLogEntity::class,
        com.medinest.professional.core.database.entity.DietaryRestrictionEntity::class,
        com.medinest.professional.core.database.entity.HydrationLogEntity::class,
        com.medinest.professional.core.database.entity.SymptomLogEntity::class,
        com.medinest.professional.core.database.entity.PhysicalActivityLogEntity::class,
        com.medinest.professional.core.database.entity.MaternalHealthEntity::class,
        com.medinest.professional.core.database.entity.MentalWellnessEntity::class,
        com.medinest.professional.core.database.entity.CarePlanEntity::class,
        com.medinest.professional.core.database.entity.CarePlanTaskEntity::class,
        com.medinest.professional.core.database.entity.ChronicCareTargetEntity::class,
        com.medinest.professional.core.database.entity.ChronicMetricLogEntity::class,
        com.medinest.professional.core.database.entity.PreventiveItemEntity::class,
        com.medinest.professional.core.database.entity.FamilyCaregiverLinkEntity::class,
        com.medinest.professional.core.database.entity.ReferralEntity::class,
        com.medinest.professional.core.database.entity.ClinicVisitEntity::class,
        com.medinest.professional.core.database.entity.RehabPlanEntity::class,
        com.medinest.professional.core.database.entity.RehabExerciseEntity::class,
        com.medinest.professional.core.database.entity.RehabSessionEntity::class,
        com.medinest.professional.core.database.entity.PatientEmergencyInfoEntity::class,
        com.medinest.professional.core.database.entity.PatientTagEntity::class,
        com.medinest.professional.core.database.entity.SurgicalHistoryEntity::class,
        com.medinest.professional.core.database.entity.SocialHistoryEntity::class,
        com.medinest.professional.core.database.entity.PatientInsuranceEntity::class,
        com.medinest.professional.core.database.entity.InvoiceEntity::class,
        com.medinest.professional.core.database.entity.InvoiceItemEntity::class,
        com.medinest.professional.core.database.entity.InvoicePaymentEntity::class,
    ],
    version = 24,
    exportSchema = true,
)
abstract class MediNestDatabase : RoomDatabase() {
    abstract fun auditLogDao(): AuditLogDao
    abstract fun activityDao(): com.medinest.professional.core.database.dao.ActivityDao
    abstract fun careExpansionDao(): com.medinest.professional.core.database.dao.CareExpansionDao
    abstract fun recordChunkDao(): com.medinest.professional.core.database.dao.RecordChunkDao
    abstract fun clinicDao(): ClinicDao
    abstract fun staffDao(): StaffDao
    abstract fun patientDao(): PatientDao
    abstract fun clinicalDao(): ClinicalDao
    abstract fun medicationDao(): MedicationDao
    abstract fun documentDao(): DocumentDao
    abstract fun pediatricDao(): PediatricDao
    abstract fun appointmentDao(): AppointmentDao
    abstract fun analyticsDao(): AnalyticsDao
    abstract fun aiDao(): AiDao
    abstract fun referenceCacheDao(): com.medinest.professional.core.database.dao.ReferenceCacheDao
    abstract fun clinicalProgramsDao(): com.medinest.professional.core.database.dao.ClinicalProgramsDao
    abstract fun patientProfileDao(): com.medinest.professional.core.database.dao.PatientProfileDao
    abstract fun billingDao(): com.medinest.professional.core.database.dao.BillingDao

    companion object {
        const val NAME = "medinest.db"
    }
}
