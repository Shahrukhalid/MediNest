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
    private val tx: TransactionRunner? = null,
) {
    /** Reads the last hash and inserts in one transaction, so concurrent writers cannot fork the chain. */
    suspend fun log(actorStaffId: String?, action: String, entityType: String, entityId: String?) {
        val write: suspend () -> Unit = {
            val id = UUID.randomUUID().toString()
            val at = clock.millis()
            val prev = dao.lastHash() ?: com.medinest.professional.core.database.entity.AuditChain.GENESIS
            dao.insert(
                AuditLogEntity(
                    id = id, actorStaffId = actorStaffId, action = action, entityType = entityType, entityId = entityId,
                    occurredAtEpochMs = at, deviceId = null, prevHash = prev,
                    hash = com.medinest.professional.core.database.entity.AuditChain.hash(prev, id, actorStaffId, action, entityType, entityId, at),
                ),
            )
        }
        if (tx != null) tx.run { write() } else write()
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
