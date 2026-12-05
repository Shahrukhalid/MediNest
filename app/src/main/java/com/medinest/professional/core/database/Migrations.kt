package com.medinest.professional.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** v1 → v2: clinic configuration and local staff accounts (Phase 2). Additive only. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `clinics` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `address` TEXT, " +
                "`phone` TEXT, `email` TEXT, `working_hours` TEXT, `timezone` TEXT NOT NULL, `logo_path` TEXT, " +
                "`practitioner_info` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "`updated_by` TEXT, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `staff_users` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, " +
                "`full_name` TEXT NOT NULL, `username` TEXT NOT NULL, `role` TEXT NOT NULL, " +
                "`is_administrator` INTEGER NOT NULL, `password_hash` TEXT NOT NULL, `password_salt` TEXT NOT NULL, " +
                "`hash_iterations` INTEGER NOT NULL, `is_active` INTEGER NOT NULL, `failed_attempts` INTEGER NOT NULL, " +
                "`locked_until` INTEGER, `created_at` INTEGER NOT NULL, `created_by` TEXT, `updated_at` INTEGER NOT NULL, " +
                "`updated_by` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`clinic_id`) REFERENCES `clinics`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_staff_users_username` ON `staff_users` (`username`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_staff_users_clinic_id` ON `staff_users` (`clinic_id`)")
    }
}

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2)
