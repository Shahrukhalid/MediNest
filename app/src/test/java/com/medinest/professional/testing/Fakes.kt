package com.medinest.professional.testing

import com.medinest.professional.core.data.TransactionRunner
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.AuditLogEntity
import com.medinest.professional.core.database.entity.ClinicEntity
import com.medinest.professional.core.database.entity.StaffUserEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MutableClock(var now: Long = 1_700_000_000_000L) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(now)
    override fun millis(): Long = now
}

/** Runs the block directly; on exception nothing has been written by fakes in a way tests rely on. */
object DirectTransactions : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = block()
}

class FakeAuditLogDao : AuditLogDao {
    val entries = MutableStateFlow<List<AuditLogEntity>>(emptyList())
    override suspend fun insert(entry: AuditLogEntity) { entries.value = entries.value + entry }
    override fun observeCount(): Flow<Int> = entries.map { it.size }
    override fun observeForEntity(type: String, id: String) =
        entries.map { l -> l.filter { it.entityType == type && it.entityId == id }.sortedByDescending { it.occurredAtEpochMs } }
    override fun observeLog(action: String?, actor: String?, limit: Int) = entries.map { l ->
        l.filter { (action == null || it.action == action) && (actor == null || it.actorStaffId == actor) }
            .sortedByDescending { it.occurredAtEpochMs }.take(limit)
            .map { com.medinest.professional.core.database.entity.AuditRow(it, null) }
    }
    override suspend fun actions() = entries.value.map { it.action }.distinct().sorted()
    override suspend fun lastHash() = entries.value.lastOrNull { it.hash != null }?.hash
    override suspend fun chained(limit: Int, offset: Int) = entries.value.filter { it.hash != null }.drop(offset).take(limit)
}

class FakeClinicDao : ClinicDao {
    val rows = MutableStateFlow<Map<String, ClinicEntity>>(emptyMap())
    override suspend fun insert(clinic: ClinicEntity) {
        check(clinic.id !in rows.value) { "duplicate" }
        rows.value = rows.value + (clinic.id to clinic)
    }
    override suspend fun update(clinic: ClinicEntity) { rows.value = rows.value + (clinic.id to clinic) }
    override suspend fun getById(id: String) = rows.value[id]
    override fun observeById(id: String) = rows.map { it[id] }
}

class FakeStaffDao : StaffDao {
    val rows = MutableStateFlow<Map<String, StaffUserEntity>>(emptyMap())
    override suspend fun insert(staff: StaffUserEntity) {
        check(staff.id !in rows.value && rows.value.values.none { it.username == staff.username }) { "constraint" }
        rows.value = rows.value + (staff.id to staff)
    }
    override suspend fun update(staff: StaffUserEntity) { rows.value = rows.value + (staff.id to staff) }
    override suspend fun findByUsername(username: String) = rows.value.values.firstOrNull { it.username == username }
    override suspend fun findById(id: String) = rows.value[id]
    override fun observeByClinic(clinicId: String) = rows.map { m -> m.values.filter { it.clinicId == clinicId } }
    override fun observeCount() = rows.map { it.size }
    override suspend fun count() = rows.value.size
    override suspend fun countActiveAdmins(clinicId: String) =
        rows.value.values.count { it.clinicId == clinicId && it.isAdministrator && it.isActive }
}
