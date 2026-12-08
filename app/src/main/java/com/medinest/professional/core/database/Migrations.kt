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

/** v3 → v4: consultations, amendments, diagnoses and vital signs (Phase 4). Additive only. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `clinical_encounters` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`doctor_staff_id` TEXT NOT NULL, `encounter_at` INTEGER NOT NULL, `status` TEXT NOT NULL, `chief_complaint` TEXT NOT NULL, " +
                "`symptoms` TEXT NOT NULL, `symptom_duration` TEXT NOT NULL, `relevant_history` TEXT NOT NULL, " +
                "`examination_findings` TEXT NOT NULL, `assessment` TEXT NOT NULL, `treatment_plan` TEXT NOT NULL, " +
                "`follow_up_instructions` TEXT NOT NULL, `follow_up_date` INTEGER, `notes` TEXT NOT NULL, `version` INTEGER NOT NULL, " +
                "`finalized_at` INTEGER, `finalized_by` TEXT, `created_at` INTEGER NOT NULL, `created_by` TEXT, `updated_at` INTEGER NOT NULL, " +
                "`updated_by` TEXT, PRIMARY KEY(`id`), " + fk("clinic_id", "clinics") + ", " + fk("patient_id", "patients") + ", " +
                fk("doctor_staff_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinical_encounters_clinic_id` ON `clinical_encounters` (`clinic_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinical_encounters_patient_id_encounter_at` ON `clinical_encounters` (`patient_id`, `encounter_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinical_encounters_doctor_staff_id` ON `clinical_encounters` (`doctor_staff_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinical_encounters_follow_up_date` ON `clinical_encounters` (`follow_up_date`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `encounter_amendments` (`id` TEXT NOT NULL, `encounter_id` TEXT NOT NULL, `field` TEXT NOT NULL, " +
                "`old_value` TEXT NOT NULL, `new_value` TEXT NOT NULL, `reason` TEXT NOT NULL, `amended_at` INTEGER NOT NULL, " +
                "`amended_by` TEXT, PRIMARY KEY(`id`), " + fk("encounter_id", "clinical_encounters") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_encounter_amendments_encounter_id` ON `encounter_amendments` (`encounter_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `diagnoses` (`id` TEXT NOT NULL, `encounter_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`description` TEXT NOT NULL, `code` TEXT, `certainty` TEXT NOT NULL, `is_primary` INTEGER NOT NULL, " +
                "`entered_in_error` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT, PRIMARY KEY(`id`), " +
                fk("encounter_id", "clinical_encounters") + ", " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diagnoses_encounter_id` ON `diagnoses` (`encounter_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diagnoses_patient_id` ON `diagnoses` (`patient_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `vital_signs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `encounter_id` TEXT, " +
                "`type` TEXT NOT NULL, `value` REAL NOT NULL, `value2` REAL, `unit` TEXT NOT NULL, `measured_at` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL, `notes` TEXT, `entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, " +
                "`recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("encounter_id", "clinical_encounters") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vital_signs_patient_id_type_measured_at` ON `vital_signs` (`patient_id`, `type`, `measured_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vital_signs_encounter_id` ON `vital_signs` (`encounter_id`)")
    }
}

/** v4 → v5: medicine catalog, prescriptions and the patient medication list (Phase 5). Additive only. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `medications` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`name_normalized` TEXT NOT NULL, `active_ingredient` TEXT NOT NULL, `ingredient_normalized` TEXT NOT NULL, `strength` TEXT, " +
                "`form` TEXT, `default_route` TEXT, `is_active` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("clinic_id", "clinics") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medications_clinic_id_name_normalized` ON `medications` (`clinic_id`, `name_normalized`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medications_ingredient_normalized` ON `medications` (`ingredient_normalized`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `prescriptions` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`encounter_id` TEXT, `prescriber_staff_id` TEXT NOT NULL, `status` TEXT NOT NULL, `pharmacy_notes` TEXT, `issued_at` INTEGER, " +
                "`cancel_reason` TEXT, `cancelled_at` INTEGER, `cancelled_by` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("clinic_id", "clinics") + ", " + fk("patient_id", "patients") + ", " +
                fk("encounter_id", "clinical_encounters") + ", " + fk("prescriber_staff_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescriptions_clinic_id` ON `prescriptions` (`clinic_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescriptions_patient_id_created_at` ON `prescriptions` (`patient_id`, `created_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescriptions_encounter_id` ON `prescriptions` (`encounter_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescriptions_prescriber_staff_id` ON `prescriptions` (`prescriber_staff_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `prescription_items` (`id` TEXT NOT NULL, `prescription_id` TEXT NOT NULL, `medication_id` TEXT, " +
                "`position` INTEGER NOT NULL, `medicine_name` TEXT NOT NULL, `active_ingredient` TEXT NOT NULL, `strength` TEXT, " +
                "`dosage` TEXT NOT NULL, `route` TEXT NOT NULL, `frequency` TEXT NOT NULL, `duration` TEXT NOT NULL, `quantity` TEXT NOT NULL, " +
                "`instructions` TEXT, `warnings_json` TEXT, `override_reason` TEXT, PRIMARY KEY(`id`), " +
                fk("prescription_id", "prescriptions") + ", " + fk("medication_id", "medications") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescription_items_prescription_id` ON `prescription_items` (`prescription_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_prescription_items_medication_id` ON `prescription_items` (`medication_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_medications` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `prescription_item_id` TEXT, " +
                "`medicine_name` TEXT NOT NULL, `active_ingredient` TEXT NOT NULL, `strength` TEXT, `dosage` TEXT, `route` TEXT, `frequency` TEXT, " +
                "`status` TEXT NOT NULL, `source` TEXT NOT NULL, `started_on` INTEGER, `stopped_on` INTEGER, `stop_reason` TEXT, `notes` TEXT, " +
                "`recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, `last_reviewed_at` INTEGER, `last_reviewed_by` TEXT, PRIMARY KEY(`id`), " +
                fk("patient_id", "patients") + ", " + fk("prescription_item_id", "prescription_items") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_medications_patient_id_status` ON `patient_medications` (`patient_id`, `status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_medications_prescription_item_id` ON `patient_medications` (`prescription_item_id`)")
    }
}

/** v5 → v6: encrypted document metadata, extracted text, annotations and laboratory reports (Phase 6). Additive only. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `medical_documents` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`category` TEXT NOT NULL, `mime_type` TEXT NOT NULL, `original_name` TEXT, `size_bytes` INTEGER NOT NULL, `sha256` TEXT NOT NULL, " +
                "`storage_path` TEXT NOT NULL, `report_date` INTEGER, `page_count` INTEGER, `ocr_status` TEXT NOT NULL, `notes` TEXT, " +
                "`is_archived` INTEGER NOT NULL, `uploaded_at` INTEGER NOT NULL, `uploaded_by` TEXT, PRIMARY KEY(`id`), " +
                fk("patient_id", "patients") + ", " + fk("uploaded_by", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medical_documents_patient_id_uploaded_at` ON `medical_documents` (`patient_id`, `uploaded_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medical_documents_uploaded_by` ON `medical_documents` (`uploaded_by`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medical_documents_category` ON `medical_documents` (`category`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `document_text` (`document_id` TEXT NOT NULL, `page` INTEGER NOT NULL, `content` TEXT NOT NULL, " +
                "`method` TEXT NOT NULL, `extracted_at` INTEGER NOT NULL, PRIMARY KEY(`document_id`, `page`), " + fk("document_id", "medical_documents") + ")",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `document_annotations` (`id` TEXT NOT NULL, `document_id` TEXT NOT NULL, `page` INTEGER, `note` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT, PRIMARY KEY(`id`), " + fk("document_id", "medical_documents") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_annotations_document_id` ON `document_annotations` (`document_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `lab_reports` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `document_id` TEXT, `report_date` INTEGER NOT NULL, " +
                "`lab_name` TEXT, `category` TEXT NOT NULL, `status` TEXT NOT NULL, `verified_at` INTEGER, `verified_by` TEXT, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("document_id", "medical_documents") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_reports_patient_id_report_date` ON `lab_reports` (`patient_id`, `report_date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_reports_document_id` ON `lab_reports` (`document_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `lab_results` (`id` TEXT NOT NULL, `report_id` TEXT NOT NULL, `position` INTEGER NOT NULL, `test_name` TEXT NOT NULL, " +
                "`test_name_normalized` TEXT NOT NULL, `value_text` TEXT NOT NULL, `value_num` REAL, `unit` TEXT NOT NULL, `ref_low` REAL, `ref_high` REAL, " +
                "`ref_text` TEXT NOT NULL, `lab_flag` TEXT NOT NULL, `source` TEXT NOT NULL, `source_page` INTEGER, `raw_line` TEXT, PRIMARY KEY(`id`), " +
                fk("report_id", "lab_reports") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_results_report_id` ON `lab_results` (`report_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_results_test_name_normalized` ON `lab_results` (`test_name_normalized`)")
    }
}

/** v6 → v7: pediatric logs, growth measurements, vaccinations and milestones (Phase 7). Additive only. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val audit = "`entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")"
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `feeding_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `fed_at` INTEGER NOT NULL, `feed_type` TEXT NOT NULL, " +
                "`side` TEXT, `duration_min` INTEGER, `quantity_ml` REAL, `notes` TEXT, $audit",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_feeding_logs_patient_id_fed_at` ON `feeding_logs` (`patient_id`, `fed_at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sleep_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `start_at` INTEGER NOT NULL, `end_at` INTEGER NOT NULL, " +
                "`sleep_kind` TEXT NOT NULL, `notes` TEXT, $audit",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sleep_logs_patient_id_start_at` ON `sleep_logs` (`patient_id`, `start_at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `growth_measurements` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `measured_on` INTEGER NOT NULL, " +
                "`weight_kg` REAL, `length_cm` REAL, `length_method` TEXT, `head_circumference_cm` REAL, `notes` TEXT, $audit",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_growth_measurements_patient_id_measured_on` ON `growth_measurements` (`patient_id`, `measured_on`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `digestion_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `occurred_at` INTEGER NOT NULL, `event_kind` TEXT NOT NULL, " +
                "`stool_consistency` TEXT, `stool_color` TEXT, `notes` TEXT, $audit",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_digestion_logs_patient_id_occurred_at` ON `digestion_logs` (`patient_id`, `occurred_at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `vaccinations` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `vaccine_name` TEXT NOT NULL, `dose_label` TEXT, " +
                "`status` TEXT NOT NULL, `given_on` INTEGER, `due_on` INTEGER, `lot_number` TEXT, `site` TEXT, `notes` TEXT, `recorded_at` INTEGER NOT NULL, " +
                "`recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vaccinations_patient_id` ON `vaccinations` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_vaccinations_due_on` ON `vaccinations` (`due_on`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `developmental_milestones` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `domain` TEXT NOT NULL, " +
                "`description` TEXT NOT NULL, `achieved_on` INTEGER, `notes` TEXT, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`), " +
                fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_developmental_milestones_patient_id` ON `developmental_milestones` (`patient_id`)")
    }
}

/** v7 → v8: appointments and reminders (Phase 8). Additive only. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `appointments` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `patient_id` TEXT, `practitioner_staff_id` TEXT, " +
                "`appointment_type` TEXT NOT NULL, `title` TEXT NOT NULL, `start_utc` INTEGER NOT NULL, `end_utc` INTEGER NOT NULL, `zone_id` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `reminder_minutes` INTEGER, `notes` TEXT, `cancel_reason` TEXT, `created_at` INTEGER NOT NULL, `created_by` TEXT, " +
                "`updated_at` INTEGER NOT NULL, `updated_by` TEXT, PRIMARY KEY(`id`), " + fk("clinic_id", "clinics") + ", " + fk("patient_id", "patients") + ", " +
                fk("practitioner_staff_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointments_clinic_id_start_utc` ON `appointments` (`clinic_id`, `start_utc`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointments_patient_id` ON `appointments` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointments_practitioner_staff_id_start_utc` ON `appointments` (`practitioner_staff_id`, `start_utc`)")
    }
}

/** v8 → v9: AI conversations, messages and clinician-reviewed analyses (Phase 10). Additive only. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_conversations` (`id` TEXT NOT NULL, `patient_id` TEXT, `staff_id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("staff_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_conversations_patient_id` ON `ai_conversations` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_conversations_staff_id_created_at` ON `ai_conversations` (`staff_id`, `created_at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_messages` (`id` TEXT NOT NULL, `conversation_id` TEXT NOT NULL, `role` TEXT NOT NULL, `content` TEXT NOT NULL, " +
                "`model` TEXT, `prompt_tokens` INTEGER, `completion_tokens` INTEGER, `sources` TEXT, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                fk("conversation_id", "ai_conversations") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_messages_conversation_id_created_at` ON `ai_messages` (`conversation_id`, `created_at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_analyses` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `message_id` TEXT, `kind` TEXT NOT NULL, " +
                "`content` TEXT NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT, `reviewed_at` INTEGER, `reviewed_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("message_id", "ai_messages") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_analyses_patient_id_status` ON `ai_analyses` (`patient_id`, `status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_analyses_message_id` ON `ai_analyses` (`message_id`)")
    }
}

/** v9 → v10: link AI analyses to lab reports, keep their sources, and cache public reference data (Phase 11). Additive only. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ai_analyses` ADD COLUMN `lab_report_id` TEXT")
        db.execSQL("ALTER TABLE `ai_analyses` ADD COLUMN `sources` TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_analyses_lab_report_id` ON `ai_analyses` (`lab_report_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `reference_cache` (`cache_key` TEXT NOT NULL, `source` TEXT NOT NULL, `payload` TEXT NOT NULL, " +
                "`retrieved_at` INTEGER NOT NULL, PRIMARY KEY(`cache_key`))",
        )
    }
}

/** v10 → v11: patient photo reference (Phase 13). Additive only. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `patients` ADD COLUMN `photo_ref` TEXT")
    }
}

/** v11 → v12: link AI analyses to documents for automatic report summaries (Phase 14). Additive only. */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ai_analyses` ADD COLUMN `document_id` TEXT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_analyses_document_id` ON `ai_analyses` (`document_id`)")
    }
}

/** v12 → v13: audit hash chain and provider-scoped AI consent (Phase B). Additive only. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `audit_logs` ADD COLUMN `prev_hash` TEXT")
        db.execSQL("ALTER TABLE `audit_logs` ADD COLUMN `hash` TEXT")
        db.execSQL("ALTER TABLE `consent_records` ADD COLUMN `provider_scope` TEXT")
    }
}

/** v13 → v14: record the AI provider on each message (Phase C). Additive only. */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ai_messages` ADD COLUMN `provider` TEXT")
    }
}

/** v14 → v15: provider-reported cost per AI answer (Phase D). Additive only. */
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `ai_messages` ADD COLUMN `cost` REAL")
    }
}

/** Phase H: passages of patient records for on-device search. */
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `record_chunks` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `source_kind` TEXT NOT NULL, `source_id` TEXT NOT NULL, `source_label` TEXT NOT NULL, `source_date` TEXT, `position` INTEGER NOT NULL, `text` TEXT NOT NULL, `content_hash` TEXT NOT NULL, `vector` BLOB, `model_id` TEXT, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_record_chunks_patient_id` ON `record_chunks` (`patient_id`)")
    }
}

/** Phase I: medication reminders, dose log and per-patient alert settings. */
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `medication_reminders` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `patient_medication_id` TEXT NOT NULL, `times` TEXT NOT NULL, `active` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_reminders_patient_id` ON `medication_reminders` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_reminders_patient_medication_id` ON `medication_reminders` (`patient_medication_id`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `medication_dose_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `reminder_id` TEXT NOT NULL, `patient_medication_id` TEXT NOT NULL, `scheduled_at` INTEGER NOT NULL, `outcome` TEXT NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_dose_logs_patient_id` ON `medication_dose_logs` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medication_dose_logs_reminder_id_scheduled_at` ON `medication_dose_logs` (`reminder_id`, `scheduled_at`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `patient_alert_prefs` (`patient_id` TEXT NOT NULL, `muted` INTEGER NOT NULL, `medications` INTEGER NOT NULL, `reports` INTEGER NOT NULL, `feed_interval_min` INTEGER, `reports_seen_at` INTEGER NOT NULL, `feed_alerted_for` TEXT, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`patient_id`))")
    }
}

/** v17 → v18: patient care expansion (nutrition, hydration, symptoms, physical activity, maternal, mental wellness, care plans, enhanced reminders & baby/sleep tracking). Additive only. */
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `feeding_logs` ADD COLUMN `food_item` TEXT")
        db.execSQL("ALTER TABLE `feeding_logs` ADD COLUMN `quantity_unit` TEXT")
        db.execSQL("ALTER TABLE `feeding_logs` ADD COLUMN `recorded_source` TEXT NOT NULL DEFAULT 'CLINICIAN'")

        db.execSQL("ALTER TABLE `sleep_logs` ADD COLUMN `wake_count` INTEGER")
        db.execSQL("ALTER TABLE `sleep_logs` ADD COLUMN `quality` TEXT")
        db.execSQL("ALTER TABLE `sleep_logs` ADD COLUMN `recorded_source` TEXT NOT NULL DEFAULT 'CLINICIAN'")

        db.execSQL("ALTER TABLE `patient_medications` ADD COLUMN `remaining_doses` INTEGER")
        db.execSQL("ALTER TABLE `patient_medications` ADD COLUMN `refill_threshold` INTEGER")
        db.execSQL("ALTER TABLE `patient_medications` ADD COLUMN `refill_alert_enabled` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `patient_medications` ADD COLUMN `last_refilled_at` INTEGER")

        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `schedule_type` TEXT NOT NULL DEFAULT 'DAILY'")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `days_of_week` TEXT")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `interval_days` INTEGER")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `anchor_date` INTEGER")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `meal_relation` TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `med_form` TEXT NOT NULL DEFAULT 'PILL'")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `dose_label` TEXT")
        db.execSQL("ALTER TABLE `medication_reminders` ADD COLUMN `snooze_minutes` INTEGER NOT NULL DEFAULT 15")

        db.execSQL("ALTER TABLE `medication_dose_logs` ADD COLUMN `snoozed_until` INTEGER")
        db.execSQL("ALTER TABLE `medication_dose_logs` ADD COLUMN `notes` TEXT")
        db.execSQL("ALTER TABLE `medication_dose_logs` ADD COLUMN `recorded_source` TEXT NOT NULL DEFAULT 'CLINICIAN'")

        db.execSQL("ALTER TABLE `patient_alert_prefs` ADD COLUMN `refill_alerts` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `patient_alert_prefs` ADD COLUMN `feeding_reminder_times` TEXT")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `active_sleep_timers` (`patient_id` TEXT NOT NULL, `sleep_kind` TEXT NOT NULL, " +
                "`started_at` INTEGER NOT NULL, `recorded_source` TEXT NOT NULL, `notes` TEXT, `started_by` TEXT, " +
                "PRIMARY KEY(`patient_id`), " + fk("patient_id", "patients") + ")",
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `nutrition_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, " +
                "`meal_type` TEXT NOT NULL, `food_items` TEXT NOT NULL, `portion` TEXT, `calories_kcal` INTEGER, `notes` TEXT, " +
                "`recorded_source` TEXT NOT NULL, `entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_nutrition_logs_patient_id_logged_at` ON `nutrition_logs` (`patient_id`, `logged_at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `dietary_restrictions` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `restriction` TEXT NOT NULL, " +
                "`category` TEXT NOT NULL, `notes` TEXT, `is_active` INTEGER NOT NULL, `recorded_source` TEXT NOT NULL, " +
                "`recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_dietary_restrictions_patient_id_is_active` ON `dietary_restrictions` (`patient_id`, `is_active`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `hydration_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, " +
                "`fluid_type` TEXT NOT NULL, `amount_ml` REAL NOT NULL, `notes` TEXT, `recorded_source` TEXT NOT NULL, " +
                "`entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_hydration_logs_patient_id_logged_at` ON `hydration_logs` (`patient_id`, `logged_at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `symptom_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `occurred_at` INTEGER NOT NULL, " +
                "`symptom_type` TEXT NOT NULL, `severity` INTEGER NOT NULL, `severity_label` TEXT NOT NULL, `duration_min` INTEGER, " +
                "`status` TEXT NOT NULL, `notes` TEXT, `recorded_source` TEXT NOT NULL, `entered_in_error` INTEGER NOT NULL, " +
                "`recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_symptom_logs_patient_id_occurred_at` ON `symptom_logs` (`patient_id`, `occurred_at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `physical_activity_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, " +
                "`category` TEXT NOT NULL, `activity_name` TEXT NOT NULL, `duration_min` INTEGER NOT NULL, `intensity` TEXT NOT NULL, " +
                "`mobility_aid` TEXT, `pain_during` INTEGER, `notes` TEXT, `recorded_source` TEXT NOT NULL, `entered_in_error` INTEGER NOT NULL, " +
                "`recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_physical_activity_logs_patient_id_logged_at` ON `physical_activity_logs` (`patient_id`, `logged_at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `maternal_health_records` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `recorded_date` INTEGER NOT NULL, " +
                "`phase` TEXT NOT NULL, `gestational_weeks` INTEGER, `gestational_days` INTEGER, `postpartum_days` INTEGER, " +
                "`fundal_height_cm` REAL, `fetal_heart_rate_bpm` INTEGER, `fetal_movements` TEXT, `bleeding_level` TEXT, " +
                "`blood_pressure_note` TEXT, `lactation_status` TEXT, `incision_status` TEXT, `notes` TEXT, " +
                "`recorded_source` TEXT NOT NULL, `entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_maternal_health_records_patient_id_recorded_date` ON `maternal_health_records` (`patient_id`, `recorded_date`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `mental_wellness_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `logged_at` INTEGER NOT NULL, " +
                "`mood_score` INTEGER NOT NULL, `mood_label` TEXT NOT NULL, `stress_level` INTEGER NOT NULL, `sleep_quality_rating` INTEGER, " +
                "`triggers` TEXT, `coping_notes` TEXT, `journal_note` TEXT, `is_private` INTEGER NOT NULL, `recorded_source` TEXT NOT NULL, " +
                "`entered_in_error` INTEGER NOT NULL, `recorded_at` INTEGER NOT NULL, `recorded_by` TEXT, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mental_wellness_logs_patient_id_logged_at` ON `mental_wellness_logs` (`patient_id`, `logged_at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `care_plans` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`category` TEXT NOT NULL, `goals` TEXT NOT NULL, `instructions` TEXT, `status` TEXT NOT NULL, `authored_by` TEXT NOT NULL, " +
                "`approved_by` TEXT, `approved_at` INTEGER, `start_date` INTEGER NOT NULL, `target_end_date` INTEGER, " +
                "`follow_up_date` INTEGER, `review_notes` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_care_plans_patient_id_status` ON `care_plans` (`patient_id`, `status`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `care_plan_tasks` (`id` TEXT NOT NULL, `care_plan_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `frequency` TEXT, `due_date` INTEGER, `status` TEXT NOT NULL, `completed_at` INTEGER, " +
                "`completed_by` TEXT, `notes` TEXT, `position` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                fk("care_plan_id", "care_plans") + ", " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_care_plan_tasks_care_plan_id` ON `care_plan_tasks` (`care_plan_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_care_plan_tasks_patient_id_due_date` ON `care_plan_tasks` (`patient_id`, `due_date`)")
    }
}

/** v18 → v19: gestational age for prematurity correction, consultation-linked docs/labs, recurring appointment series. Additive only. */
val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `patients` ADD COLUMN `gestational_age_weeks` INTEGER")
        db.execSQL("ALTER TABLE `medical_documents` ADD COLUMN `encounter_id` TEXT REFERENCES `clinical_encounters`(`id`) ON DELETE RESTRICT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_medical_documents_encounter_id` ON `medical_documents` (`encounter_id`)")
        db.execSQL("ALTER TABLE `lab_reports` ADD COLUMN `encounter_id` TEXT REFERENCES `clinical_encounters`(`id`) ON DELETE RESTRICT")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_reports_encounter_id` ON `lab_reports` (`encounter_id`)")
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `series_id` TEXT")
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `recurrence_rule` TEXT")
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `recurrence_end_utc` INTEGER")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointments_series_id` ON `appointments` (`series_id`)")
    }
}

/** v19 → v20: Chronic disease management targets & metric logs + preventive care schedules & family history. */
val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chronic_care_targets` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `condition_type` TEXT NOT NULL, " +
                "`target_label` TEXT NOT NULL, `target_min` REAL, `target_max` REAL, `unit` TEXT NOT NULL, `notes` TEXT, " +
                "`approved_by_doctor_id` TEXT, `approved_at` INTEGER, `active` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "`created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " +
                fk("approved_by_doctor_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronic_care_targets_patient_id_active` ON `chronic_care_targets` (`patient_id`, `active`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronic_care_targets_approved_by_doctor_id` ON `chronic_care_targets` (`approved_by_doctor_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chronic_metric_logs` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `target_id` TEXT, " +
                "`condition_type` TEXT NOT NULL, `metric_name` TEXT NOT NULL, `value_num` REAL NOT NULL, `value2_num` REAL, `unit` TEXT NOT NULL, " +
                "`recorded_at` INTEGER NOT NULL, `entry_source` TEXT NOT NULL, `notes` TEXT, `entered_in_error` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " +
                fk("target_id", "chronic_care_targets") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronic_metric_logs_patient_id_recorded_at` ON `chronic_metric_logs` (`patient_id`, `recorded_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronic_metric_logs_target_id` ON `chronic_metric_logs` (`target_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `preventive_items` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `detail` TEXT NOT NULL, `due_on_epoch_day` INTEGER, `completed_on_epoch_day` INTEGER, " +
                "`status` TEXT NOT NULL, `risk_level` TEXT, `family_relation` TEXT, `notes` TEXT, `entered_in_error` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_preventive_items_patient_id_due_on_epoch_day` ON `preventive_items` (`patient_id`, `due_on_epoch_day`)")
    }
}

/** v20 → v21: Family & caregiver consent delegation + specialist referrals. */
val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `family_caregiver_links` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `related_patient_id` TEXT, " +
                "`caregiver_name` TEXT NOT NULL, `relationship` TEXT NOT NULL, `phone` TEXT, `consent_granted` INTEGER NOT NULL, " +
                "`consent_recorded_at` INTEGER, `can_log_care` INTEGER NOT NULL, `can_receive_reminders` INTEGER NOT NULL, " +
                "`can_view_clinical_summary` INTEGER NOT NULL, `active` INTEGER NOT NULL, `notes` TEXT, `created_at` INTEGER NOT NULL, " +
                "`created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " +
                fk("related_patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_caregiver_links_patient_id_active` ON `family_caregiver_links` (`patient_id`, `active`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_family_caregiver_links_related_patient_id` ON `family_caregiver_links` (`related_patient_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `referrals` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `encounter_id` TEXT, `document_id` TEXT, " +
                "`specialty` TEXT NOT NULL, `referred_to_name` TEXT NOT NULL, `referred_to_facility` TEXT, `priority` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `reason` TEXT NOT NULL, `clinical_summary` TEXT, `outcome_notes` TEXT, `outcome_at` INTEGER, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " +
                fk("encounter_id", "clinical_encounters") + ", " + fk("document_id", "medical_documents") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_patient_id_created_at` ON `referrals` (`patient_id`, `created_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_encounter_id` ON `referrals` (`encounter_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_referrals_document_id` ON `referrals` (`document_id`)")
    }
}

/** v21 → v22: Clinic queue / triage workflow + physiotherapy / rehabilitation tracking. */
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `clinic_visits` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `appointment_id` TEXT, " +
                "`encounter_id` TEXT, `checked_in_at` INTEGER NOT NULL, `triage_acuity` TEXT NOT NULL, `triage_notes` TEXT, " +
                "`chief_complaint` TEXT, `stage` TEXT NOT NULL, `assigned_doctor_id` TEXT, `discharge_summary` TEXT, " +
                "`follow_up_instructions` TEXT, `discharged_at` INTEGER, `created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("appointment_id", "appointments") + ", " +
                fk("encounter_id", "clinical_encounters") + ", " + fk("assigned_doctor_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinic_visits_stage_checked_in_at` ON `clinic_visits` (`stage`, `checked_in_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinic_visits_patient_id` ON `clinic_visits` (`patient_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinic_visits_appointment_id` ON `clinic_visits` (`appointment_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinic_visits_encounter_id` ON `clinic_visits` (`encounter_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clinic_visits_assigned_doctor_id` ON `clinic_visits` (`assigned_doctor_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `rehab_plans` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`injury_or_condition` TEXT NOT NULL, `goals` TEXT NOT NULL, `frequency` TEXT NOT NULL, `approved_by_doctor_id` TEXT, " +
                "`approved_at` INTEGER, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ", " + fk("approved_by_doctor_id", "staff_users") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rehab_plans_patient_id_status` ON `rehab_plans` (`patient_id`, `status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rehab_plans_approved_by_doctor_id` ON `rehab_plans` (`approved_by_doctor_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `rehab_exercises` (`id` TEXT NOT NULL, `plan_id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`sets` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `duration_min` INTEGER, `instructions` TEXT, `sort_order` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("plan_id", "rehab_plans") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rehab_exercises_plan_id` ON `rehab_exercises` (`plan_id`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `rehab_sessions` (`id` TEXT NOT NULL, `plan_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`session_at` INTEGER NOT NULL, `mobility_score` INTEGER NOT NULL, `pain_score` INTEGER NOT NULL, `milestone_note` TEXT, " +
                "`completed_exercises` INTEGER NOT NULL, `entered_in_error` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("plan_id", "rehab_plans") + ", " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rehab_sessions_patient_id_session_at` ON `rehab_sessions` (`patient_id`, `session_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rehab_sessions_plan_id` ON `rehab_sessions` (`plan_id`)")
    }
}

/** v22 → v23: emergency info and identifiers, patient tags and alert flags, surgical history, social history. */
val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_emergency_info` (`patient_id` TEXT NOT NULL, `national_id` TEXT, `passport_number` TEXT, " +
                "`preferred_language` TEXT, `organ_donor` INTEGER, `advance_directive` TEXT NOT NULL, `directive_notes` TEXT, " +
                "`critical_alert` TEXT, `updated_at` INTEGER NOT NULL, `updated_by` TEXT NOT NULL, PRIMARY KEY(`patient_id`), " +
                fk("patient_id", "patients") + ")",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_tags` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                "`color` TEXT NOT NULL, `is_alert` INTEGER NOT NULL, `active` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                "`created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_tags_patient_id_active` ON `patient_tags` (`patient_id`, `active`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `surgical_history` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `procedure_name` TEXT NOT NULL, " +
                "`performed_on_epoch_day` INTEGER, `facility` TEXT, `complications` TEXT, `notes` TEXT, `entered_in_error` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_surgical_history_patient_id` ON `surgical_history` (`patient_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `social_history` (`patient_id` TEXT NOT NULL, `smoking` TEXT NOT NULL, `pack_years` REAL, " +
                "`alcohol` TEXT NOT NULL, `substance_use` TEXT, `occupation` TEXT, `physical_activity` TEXT, `diet` TEXT, " +
                "`living_situation` TEXT, `updated_at` INTEGER NOT NULL, `updated_by` TEXT NOT NULL, PRIMARY KEY(`patient_id`), " +
                fk("patient_id", "patients") + ")",
        )
    }
}

/** v23 → v24: patient insurance, invoices, invoice items and payments. */
val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `patient_insurance` (`id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, `payer_name` TEXT NOT NULL, " +
                "`plan_name` TEXT, `member_id` TEXT NOT NULL, `group_number` TEXT, `holder_name` TEXT, `holder_relation` TEXT, " +
                "`valid_from_epoch_day` INTEGER, `valid_to_epoch_day` INTEGER, `is_primary` INTEGER NOT NULL, `active` INTEGER NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, PRIMARY KEY(`id`), " + fk("patient_id", "patients") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_insurance_patient_id_active` ON `patient_insurance` (`patient_id`, `active`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `invoices` (`id` TEXT NOT NULL, `clinic_id` TEXT NOT NULL, `patient_id` TEXT NOT NULL, " +
                "`invoice_number` INTEGER NOT NULL, `encounter_id` TEXT, `insurance_id` TEXT, `issued_at` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                "`currency` TEXT NOT NULL, `subtotal_minor` INTEGER NOT NULL, `discount_minor` INTEGER NOT NULL, `total_minor` INTEGER NOT NULL, " +
                "`paid_minor` INTEGER NOT NULL, `notes` TEXT, `void_reason` TEXT, `created_at` INTEGER NOT NULL, `created_by` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("clinic_id", "clinics") + ", " + fk("patient_id", "patients") + ", " +
                fk("encounter_id", "clinical_encounters") + ", " + fk("insurance_id", "patient_insurance") + ")",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_invoices_clinic_id_invoice_number` ON `invoices` (`clinic_id`, `invoice_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoices_patient_id_issued_at` ON `invoices` (`patient_id`, `issued_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoices_encounter_id` ON `invoices` (`encounter_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoices_insurance_id` ON `invoices` (`insurance_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `invoice_items` (`id` TEXT NOT NULL, `invoice_id` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`quantity` INTEGER NOT NULL, `unit_price_minor` INTEGER NOT NULL, `amount_minor` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("invoice_id", "invoices") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoice_items_invoice_id` ON `invoice_items` (`invoice_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `invoice_payments` (`id` TEXT NOT NULL, `invoice_id` TEXT NOT NULL, `amount_minor` INTEGER NOT NULL, " +
                "`method` TEXT NOT NULL, `reference` TEXT, `received_at` INTEGER NOT NULL, `received_by` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`), " + fk("invoice_id", "invoices") + ")",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoice_payments_invoice_id` ON `invoice_payments` (`invoice_id`)")
    }
}

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24)
