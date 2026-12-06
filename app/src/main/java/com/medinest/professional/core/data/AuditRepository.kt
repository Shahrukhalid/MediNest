package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

data class AuditEntry(val action: String, val entityType: String, val entityId: String?, val actorName: String?, val at: Instant)

/** Read-only audit trail for administrators. The table has no update or delete path. */
@Singleton
class AuditRepository @Inject constructor(private val dao: AuditLogDao, private val sessions: SessionManager) {
    fun observe(action: String?, limit: Int = 500): Flow<List<AuditEntry>> = flow {
        sessions.require(Permission.VIEW_AUDIT_LOG)
        emitAll(dao.observeLog(action, null, limit.coerceIn(1, 2000)).map { l ->
            l.map { AuditEntry(it.log.action, it.log.entityType, it.log.entityId, it.actorName, Instant.ofEpochMilli(it.log.occurredAtEpochMs)) }
        })
    }

    data class Integrity(val ok: Boolean, val checked: Int, val brokenAt: Instant?)

    /** Recomputes the whole chain. Any edited, inserted or deleted chained entry breaks it. */
    suspend fun verify(): Integrity {
        sessions.require(Permission.VIEW_AUDIT_LOG)
        var prev: String? = null
        var checked = 0
        var offset = 0
        while (true) {
            val page = dao.chained(500, offset)
            if (page.isEmpty()) break
            for (e in page) {
                val expectedPrev = prev ?: e.prevHash // the first chained entry may follow legacy, unhashed rows
                val ok = e.prevHash == expectedPrev && e.hash == com.medinest.professional.core.database.entity.AuditChain.hash(
                    e.prevHash.orEmpty(), e.id, e.actorStaffId, e.action, e.entityType, e.entityId, e.occurredAtEpochMs)
                if (!ok) return Integrity(false, checked, Instant.ofEpochMilli(e.occurredAtEpochMs))
                prev = e.hash; checked++
            }
            offset += page.size
        }
        return Integrity(true, checked, null)
    }

    suspend fun actions(): List<String> {
        sessions.require(Permission.VIEW_AUDIT_LOG)
        return dao.actions()
    }
}
