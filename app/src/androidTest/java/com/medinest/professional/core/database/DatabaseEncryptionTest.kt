package com.medinest.professional.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.entity.AuditLogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val name = "encryption_test.db"
    private val key = "x'" + "ab".repeat(32) + "'"

    @Test fun plaintextDatabaseIsEncryptedInPlaceAndNeedsTheKey() = runTest {
        DatabaseEncryption.loadLibrary()
        ctx.deleteDatabase(name)
        val plain = Room.databaseBuilder(ctx, MediNestDatabase::class.java, name).build()
        plain.auditLogDao().insert(AuditLogEntity("a1", null, "SENSITIVE_MARKER", "patient", "p1", 1L, null))
        plain.close()
        val file = ctx.getDatabasePath(name)
        assertTrue(DatabaseEncryption.isPlaintext(file))

        assertTrue(DatabaseEncryption.encryptIfPlaintext(ctx, name, key))
        assertFalse(DatabaseEncryption.isPlaintext(file))
        assertFalse("table contents must not be readable on disk", String(file.readBytes(), Charsets.ISO_8859_1).contains("SENSITIVE_MARKER"))
        assertFalse("second call is a no-op", DatabaseEncryption.encryptIfPlaintext(ctx, name, key))

        val enc = Room.databaseBuilder(ctx, MediNestDatabase::class.java, name).openHelperFactory(SupportOpenHelperFactory(key.toByteArray())).build()
        assertEquals(1, enc.auditLogDao().observeCount().first())
        enc.close()

        val wrong = Room.databaseBuilder(ctx, MediNestDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(("x'" + "cd".repeat(32) + "'").toByteArray())).build()
        assertTrue("a wrong key must not open the database", runCatching { wrong.auditLogDao().observeCount().first() }.isFailure)
        runCatching { wrong.close() }
        ctx.deleteDatabase(name)
    }
}
