package com.medinest.professional.core.security

import kotlinx.coroutines.asContextElement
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

    /**
     * The session most recently locked by inactivity or "Lock now", kept in memory only so a biometric check can
     * resume it. Cleared by sign-out and lost on process death (then the password is required).
     */
    private var locked: Session? = null
    private var lockedAt = 0L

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
        _session.value?.let { locked = it; lockedAt = clock.millis() }
        _session.value = null
    }

    /** Ends the session completely; biometric resume is no longer possible. */
    fun signOut() {
        locked = null
        _session.value = null
    }

    /** The locked session that may be resumed by biometrics, if it is not older than [MAX_RESUME_MS]. */
    fun resumable(): Session? = locked?.takeIf { clock.millis() - lockedAt < MAX_RESUME_MS }

    fun resume(expected: Session) {
        check(locked == expected) { "No matching locked session" }
        locked = null
        start(expected)
    }

    /**
     * The account a background job acts for (Report review, daily report) while nobody is signed in. Set only inside
     * [actingAs] and only for that coroutine, so it never leaks to the UI or other work.
     */
    private val actor = ThreadLocal<Session?>()

    fun current(): Session? = _session.value ?: actor.get()

    /** Runs [block] as [s]: providers and per-account keys then resolve for that account, not the clinic default. */
    suspend fun <T> actingAs(s: Session, block: suspend () -> T): T =
        kotlinx.coroutines.withContext(actor.asContextElement(s)) { block() }

    /** Throws when there is no session or it lacks [permission]. Used by repositories (data-layer enforcement). */
    fun require(permission: Permission): Session {
        val s = current() ?: throw AccessDeniedException(permission)
        if (!s.has(permission)) throw AccessDeniedException(permission)
        return s
    }

    /** Throws unless the session holds at least one of [anyOf]. */
    fun requireAny(vararg anyOf: Permission): Session {
        val s = current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        return s
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5 * 60 * 1000L
        const val MAX_RESUME_MS = 12 * 60 * 60 * 1000L
    }
}
