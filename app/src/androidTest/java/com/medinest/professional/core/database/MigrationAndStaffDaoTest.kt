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
