package com.medinest.professional.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Upgrades a v22 database (the last release before patient profile extras and billing) to the current v24 and
 * checks that Room accepts the result and that existing patient records survive. Uses the committed schema files
 * in app/schemas (22.json, 24.json).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), MediNestDatabase::class.java)

    @Test fun upgrade_22_to_24_keeps_patients() {
        helper.createDatabase(DB, 22).use { db ->
            db.execSQL(
                "INSERT INTO patients (id, clinic_id, patient_number, full_name, name_normalized, date_of_birth, sex, " +
                    "registered_at, is_archived, created_at, updated_at) " +
                    "VALUES ('p1', 'c1', 1, 'Zainab Malik', 'zainab malik', 0, 'FEMALE', 0, 0, 0, 0)",
            )
        }
        helper.runMigrationsAndValidate(DB, 24, true, MIGRATION_22_23, MIGRATION_23_24).use { db ->
            db.query("SELECT full_name FROM patients WHERE id = 'p1'").use { c ->
                c.moveToFirst()
                assertEquals("Zainab Malik", c.getString(0))
            }
            // New v23/v24 tables exist and are empty.
            listOf("patient_emergency_info", "patient_tags", "surgical_history", "social_history", "patient_insurance", "invoices", "invoice_items", "invoice_payments").forEach { t ->
                db.query("SELECT COUNT(*) FROM $t").use { c -> c.moveToFirst(); assertEquals(t, 0, c.getInt(0)) }
            }
        }
    }

    private companion object { const val DB = "migration-test" }
}
