package com.medinest.professional.core.data

import androidx.room.withTransaction
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.database.dao.AuditLogDao
import com.medinest.professional.core.database.entity.AuditLogEntity
import java.time.Clock
import java.util.UUID
import javax.inject.Inject

/** Abstraction over database transactions so repositories stay unit-testable. */
interface TransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

class RoomTransactionRunner(private val db: MediNestDatabase) : TransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = db.withTransaction { block() }
}

/** Writes identifiers and action names only, never clinical content or credentials. */
class AuditLogger @Inject constructor(
    private val dao: AuditLogDao,
    private val clock: Clock,
) {
    suspend fun log(actorStaffId: String?, action: String, entityType: String, entityId: String?) {
        dao.insert(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                actorStaffId = actorStaffId,
                action = action,
                entityType = entityType,
                entityId = entityId,
                occurredAtEpochMs = clock.millis(),
                deviceId = null,
            ),
        )
    }
}

object AuditAction {
    const val SETUP = "SETUP"
    const val LOGIN = "LOGIN"
    const val LOGIN_FAILED = "LOGIN_FAILED"
    const val LOGOUT = "LOGOUT"
    const val CREATE = "CREATE"
    const val UPDATE = "UPDATE"
    const val ACTIVATE = "ACTIVATE"
    const val DEACTIVATE = "DEACTIVATE"
    const val PASSWORD_RESET = "PASSWORD_RESET"
}
