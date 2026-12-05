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
import com.medinest.professional.core.database.entity.ConsentRecordEntity
import com.medinest.professional.core.database.entity.MedicalConditionEntity
import com.medinest.professional.core.database.entity.PatientAllergyEntity
import com.medinest.professional.core.database.entity.PatientContactEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.StaffPatientAccessEntity

/**
 * Room is the single source of truth (spec Part 19).
 * v1: audit log. v2: clinics, staff. v3: patients and related records; clinical entities are added phase by phase with
 * explicit migrations (see docs/DATABASE_SCHEMA.md). Encryption at rest is added in Phase 12.
 */
@Database(
    entities = [
        AuditLogEntity::class, ClinicEntity::class, StaffUserEntity::class,
        PatientEntity::class, PatientContactEntity::class, PatientAllergyEntity::class,
        MedicalConditionEntity::class, StaffPatientAccessEntity::class, ConsentRecordEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class MediNestDatabase : RoomDatabase() {
    abstract fun auditLogDao(): AuditLogDao
    abstract fun clinicDao(): ClinicDao
    abstract fun staffDao(): StaffDao
    abstract fun patientDao(): PatientDao

    companion object {
        const val NAME = "medinest.db"
    }
}
