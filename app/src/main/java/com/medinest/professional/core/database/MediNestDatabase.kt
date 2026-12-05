package com.medinest.professional.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.entity.AuditLogEntity

/**
 * Room is the single source of truth (spec Part 19).
 * Version 1 holds the append-only audit log; clinical entities are added phase by phase with
 * explicit migrations (see docs/DATABASE_SCHEMA.md). Encryption at rest is added in Phase 12.
 */
@Database(
    entities = [AuditLogEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class MediNestDatabase : RoomDatabase() {
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        const val NAME = "medinest.db"
    }
}
