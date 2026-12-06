package com.medinest.professional.core.security

import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory session only: nothing is persisted, so process death always requires signing in again.
 * The session locks automatically after [timeoutMs] without user interaction.
 */
@Singleton
class SessionManager(private val clock: Clock, val timeoutMs: Long) {
    @Inject constructor(clock: Clock) : this(clock, DEFAULT_TIMEOUT_MS)

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    /** Username of the last signed-in account, kept only to prefill the lock screen. */
    var lastUsername: String? = null
        private set

    private var lastActiveAt = 0L

    fun start(session: Session) {
        lastActiveAt = clock.millis()
        lastUsername = session.username
        _session.value = session
    }

    fun touch() {
        if (_session.value != null) lastActiveAt = clock.millis()
    }

    /** Returns true if the session was locked by this call. */
    fun lockIfIdle(): Boolean {
        if (_session.value == null) return false
        if (clock.millis() - lastActiveAt < timeoutMs) return false
        lock()
        return true
    }

    fun lock() {
        _session.value = null
    }

    fun current(): Session? = _session.value

    /** Throws when there is no session or it lacks [permission]. Used by repositories (data-layer enforcement). */
    fun require(permission: Permission): Session {
        val s = _session.value ?: throw AccessDeniedException(permission)
        if (!s.has(permission)) throw AccessDeniedException(permission)
        return s
    }

    /** Throws unless the session holds at least one of [anyOf]. */
    fun requireAny(vararg anyOf: Permission): Session {
        val s = _session.value ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        return s
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
