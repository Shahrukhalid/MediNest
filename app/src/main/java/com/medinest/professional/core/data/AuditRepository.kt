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

    suspend fun actions(): List<String> {
        sessions.require(Permission.VIEW_AUDIT_LOG)
        return dao.actions()
    }
}
