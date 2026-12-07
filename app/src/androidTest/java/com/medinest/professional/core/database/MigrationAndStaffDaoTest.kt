package com.medinest.professional.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationAndStaffDaoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Builds a real v1 database with the v1 schema and data, then lets Room migrate and validate it. */
    @Test
    fun migratesV1ToV2KeepingAuditLog() = runTest {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val v1 = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `audit_logs` (`id` TEXT NOT NULL, `actor_staff_id` TEXT, `action` TEXT NOT NULL, " +
                                "`entity_type` TEXT NOT NULL, `entity_id` TEXT, `occurred_at_epoch_ms` INTEGER NOT NULL, `device_id` TEXT, PRIMARY KEY(`id`))",
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_entity_type_entity_id` ON `audit_logs` (`entity_type`, `entity_id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_occurred_at_epoch_ms` ON `audit_logs` (`occurred_at_epoch_ms`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_actor_staff_id` ON `audit_logs` (`actor_staff_id`)")
                        db.execSQL("INSERT INTO audit_logs VALUES ('a1', NULL, 'TEST', 'x', NULL, 1, NULL)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            ).build(),
        )
        v1.writableDatabase.close()
        v1.close()

        val db = Room.databaseBuilder(context, MediNestDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            assertEquals(1, db.auditLogDao().observeCount().first())
            assertEquals(0, db.staffDao().count())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migratesV17ToV18PreservingExistingDataAndSchema() = runTest {
        val name = "migration-17-18.db"
        context.deleteDatabase(name)
        val v17Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(
                object : SupportSQLiteOpenHelper.Callback(17) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `audit_logs` (`id` TEXT NOT NULL, `actor_staff_id` TEXT, `action` TEXT NOT NULL, " +
                                "`entity_type` TEXT NOT NULL, `entity_id` TEXT, `occurred_at_epoch_ms` INTEGER NOT NULL, `device_id` TEXT, PRIMARY KEY(`id`))",
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_entity_type_entity_id` ON `audit_logs` (`entity_type`, `entity_id`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_occurred_at_epoch_ms` ON `audit_logs` (`occurred_at_epoch_ms`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_logs_actor_staff_id` ON `audit_logs` (`actor_staff_id`)")
                        listOf(
                            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                            MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                            MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17,
                        ).forEach { it.migrate(db) }
                        db.execSQL("INSERT INTO clinics VALUES ('c1', 'Clinic', NULL, NULL, NULL, NULL, 'UTC', NULL, NULL, 1, 1, NULL)")
                        db.execSQL("INSERT INTO staff_users VALUES ('s1', 'c1', 'Dr', 'doc', 'DOCTOR', 1, 'h', 's', 1, 1, 0, NULL, 1, NULL, 1, NULL)")
                        db.execSQL("INSERT INTO patients VALUES ('p1', 'c1', 1, 'Baby', 'baby', 20000, 'FEMALE', NULL, NULL, NULL, NULL, NULL, 's1', NULL, 1, 0, 1, 's1', 1, 's1', NULL)")
                        db.execSQL("INSERT INTO feeding_logs VALUES ('f1', 'p1', 1000, 'BREAST', 'LEFT', 12, NULL, 'Good', 0, 1000, 's1')")
                        db.execSQL("INSERT INTO sleep_logs VALUES ('sl1', 'p1', 1000, 5000, 'NAP', NULL, 0, 5000, 's1')")
                        db.execSQL("INSERT INTO patient_medications VALUES ('pm1', 'p1', NULL, 'Amox', 'Amoxicillin', '500mg', '1 tab', 'Oral', 'BID', 'ACTIVE', 'EXTERNAL', 20000, NULL, NULL, NULL, 1000, 's1', NULL, NULL)")
                        db.execSQL("INSERT INTO medication_reminders VALUES ('mr1', 'p1', 'pm1', '08:00,20:00', 1, 1000, 's1')")
                        db.execSQL("INSERT INTO medication_dose_logs VALUES ('dl1', 'p1', 'mr1', 'pm1', 1000, 'GIVEN', 1005, 's1')")
                        db.execSQL("INSERT INTO patient_alert_prefs VALUES ('p1', 0, 1, 1, 180, 1000, NULL, 1000)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            ).build(),
        )
        v17Helper.writableDatabase.close()
        v17Helper.close()

        val db = Room.databaseBuilder(context, MediNestDatabase::class.java, name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val feeding = db.pediatricDao().observeFeeding("p1").first().single()
            assertEquals("CLINICIAN", feeding.recordedSource)
            val reminder = db.activityDao().reminder("mr1")!!
            assertEquals("DAILY", reminder.scheduleType)
            assertEquals("NONE", reminder.mealRelation)
            assertEquals("PILL", reminder.medForm)
            assertEquals(15, reminder.snoozeMinutes)
            assertTrue(db.activityDao().prefs("p1")!!.refillAlerts)
            val p1 = db.patientDao().getById("p1")!!
            assertEquals(null, p1.gestationalAgeWeeks)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun usernameIsUnique() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, MediNestDatabase::class.java).build()
        try {
            db.clinicDao().insert(ClinicEntity("c1", "Clinic", null, null, null, null, "UTC", null, null, 0, 0, null))
            db.staffDao().insert(staff("s1", "amy"))
            try {
                db.staffDao().insert(staff("s2", "amy"))
                fail("duplicate username accepted")
            } catch (expected: SQLiteConstraintException) {
            }
            assertEquals(1, db.staffDao().count())
        } finally {
            db.close()
        }
    }

    private fun staff(id: String, username: String) = StaffUserEntity(
        id, "c1", "Amy", username, "NURSE", false, "h", "s", 1, true, 0, null, 0, null, 0, null,
    )
}
