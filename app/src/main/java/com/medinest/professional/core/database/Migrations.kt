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

private fun fk(col: String, table: String, onDelete: String = "RESTRICT") =
    "FOREIGN KEY(`$col`) REFERENCES `$table`(`id`) ON UPDATE NO ACTION ON DELETE $onDelete"

/** v2 → v3: patients and their demographic/allergy/condition/contact/consent/access records (Phase 3). */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patients` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `patient_number` INTEGER NOT NULL, " +
                "`full_name` TEXT NOT NULL, `name_normalized` TEXT NOT NULL, `date_of_birth` INTEGER NOT NULL, `sex` TEXT NOT NULL, " +
                "`phone` TEXT, `phone_digits` TEXT, `email` TEXT, `address` TEXT, `blood_group` TEXT, `responsible_staff_id` TEXT, " +
                "`notes` TEXT, `registered_at` INTEGER NOT NULL, `is_archived` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "`created_by` TEXT, `updated_at` INTEGER NOT NULL, `updated_by` TEXT, PRIMARY KEY(`id`), " +
                fk("clinic_id", "clinics") + ", " + fk("responsible_staff_id", "staff_users") + ")",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_patients_clinic_id_patient_number` ON `patients` (`clinic_id`, `patient_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patients_name_normalized` ON `patients` (`name_normalized`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patients_phone_digits` ON `patients` (`phone_digits`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patients_responsible_staff_id` ON `patients` (`responsible_staff_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patients_date_of_birth` ON `patients` (`date_of_birth`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_contacts` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`relationship` TEXT, `phone` TEXT, `is_emergency` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_contacts_patient_id` ON `patient_contacts` (`patient_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_allergies` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `substance` TEXT NOT NULL, " +
                "`reaction` TEXT, `severity` TEXT NOT NULL, `is_active` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_allergies_patient_id` ON `patient_allergies` (`patient_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `medical_conditions` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `notes` TEXT, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medical_conditions_patient_id` ON `medical_conditions` (`patient_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `staff_patient_access` (`patient_id` TEXT NOT NULL, `staff_id` TEXT NOT NULL, " +
                "`granted_at` INTEGER NOT NULL, `granted_by` TEXT, PRIMARY KEY(`patient_id`, `staff_id`), " +
                fk("patient_id", "patients", "CASCADE") + ", " + fk("staff_id", "staff_users", "CASCADE") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_staff_patient_access_staff_id` ON `staff_patient_access` (`staff_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `consent_records` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `consent_type` TEXT NOT NULL, " +
                "`granted` INTEGER NOT NULL, `notes` TEXT, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_consent_records_patient_id` ON `consent_records` (`patient_id`)")
    }
}

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
