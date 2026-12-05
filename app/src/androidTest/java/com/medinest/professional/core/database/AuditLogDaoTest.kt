package com.medinest.professional.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.database.entity.AuditLogEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuditLogDaoTest {
    private lateinit var db: MediNestDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MediNestDatabase::class.java).build()
    }

    @After fun close() = db.close()

    @Test
    fun insertAndCount() = runTest {
        val dao = db.auditLogDao()
        dao.insert(AuditLogEntity("a1", "staff-1", "CREATE", "patient", "p1", 1_000L, null))
        dao.insert(AuditLogEntity("a2", "staff-1", "UPDATE", "patient", "p1", 2_000L, null))
        assertEquals(2, dao.observeCount().first())
        assertEquals(listOf("a2", "a1"), dao.observeForEntity("patient", "p1").first().map { it.id })
    }
}
