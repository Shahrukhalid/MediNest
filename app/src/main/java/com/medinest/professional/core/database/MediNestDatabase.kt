package com.medinest.professional.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.AuditLogEntity
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity

/**
 * Room is the single source of truth (spec Part 19).
 * v1: append-only audit log. v2: clinics and staff accounts; clinical entities are added phase by phase with
 * explicit migrations (see docs/DATABASE_SCHEMA.md). Encryption at rest is added in Phase 12.
 */
@Database(
    entities = [AuditLogEntity::class, ClinicEntity::class, StaffUserEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class MediNestDatabase : RoomDatabase() {
    abstract fun auditLogDao(): AuditLogDao
    abstract fun clinicDao(): ClinicDao
    abstract fun staffDao(): StaffDao

    companion object {
        const val NAME = "medinest.db"
    }
}
