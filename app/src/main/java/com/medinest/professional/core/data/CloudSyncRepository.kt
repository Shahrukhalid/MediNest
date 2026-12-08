package com.medinest.professional.core.data

import android.os.Build
import com.medinest.professional.core.cloud.CloudClient
import com.medinest.professional.core.cloud.CloudException
import com.medinest.professional.core.cloud.CloudSession
import com.medinest.professional.core.cloud.CloudSnapshot
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the app shows about MediNest Cloud on this phone. */
data class CloudState(
    val configured: Boolean,
    val email: String? = null,
    val autoSync: Boolean = false,
    val lastSyncAt: Instant? = null,
)

/**
 * MediNest Cloud: one account (email and password) that brings the same records to any phone.
 *
 * The workspace is uploaded as an end-to-end encrypted snapshot (the regular AES-256 backup format) protected by an
 * encryption password the user chooses. Google stores only ciphertext. On a new phone the user signs in to the
 * cloud account, enters the encryption password, and the newest snapshot is restored; after that the local
 * MediNest sign-in works as before. With automatic sync on, the encryption password is kept on this phone only,
 * encrypted with the device key, and a fresh snapshot is uploaded when the app goes to the background.
 */
@Singleton
class CloudSyncRepository @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val client: CloudClient,
    private val secrets: SecretStore,
    private val backups: BackupRepository,
    private val sessions: SessionManager,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<CloudState> = _state.asStateFlow()

    private fun load(): CloudState {
        val s = session()
        return CloudState(
            configured = client.configured,
            email = s?.email,
            autoSync = runCatching { secrets.get(SYNC_PW) }.getOrNull() != null,
            lastSyncAt = runCatching { secrets.get(LAST_SYNC)?.let(Instant::parse) }.getOrNull(),
        )
    }

    private fun session(): CloudSession? = runCatching {
        secrets.get(SESSION)?.let { j ->
            JSONObject(j).run { CloudSession(getString("uid"), getString("email"), getString("id"), getString("refresh"), getLong("exp")) }
        }
    }.getOrNull()

    private fun save(s: CloudSession?) {
        secrets.put(
            SESSION,
            s?.let { JSONObject().put("uid", it.uid).put("email", it.email).put("id", it.idToken).put("refresh", it.refreshToken).put("exp", it.expiresAt).toString() },
        )
        _state.value = load()
    }

    /** A valid session, refreshing the ID token when it is about to expire. */
    private fun fresh(): CloudSession {
        val s = session() ?: throw CloudException("Sign in to MediNest Cloud first.")
        if (System.currentTimeMillis() < s.expiresAt) return s
        return try { client.refresh(s).also(::save) } catch (e: CloudException) {
            if (e.code in setOf("TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN", "USER_NOT_FOUND", "USER_DISABLED")) save(null)
            throw e
        }
    }

    suspend fun signIn(email: String, password: String) = withContext(Dispatchers.IO) { save(client.signIn(email, password)) }

    suspend fun signUp(email: String, password: String) = withContext(Dispatchers.IO) {
        if (password.length < 8) throw CloudException("Use at least 8 characters for the cloud password.")
        save(client.signUp(email, password))
    }

    suspend fun signInWithGoogle(googleIdToken: String) = withContext(Dispatchers.IO) { save(client.signInWithGoogle(googleIdToken)) }

    suspend fun resetPassword(email: String) = withContext(Dispatchers.IO) { client.sendPasswordReset(email) }

    /** Signs out on this phone only; the cloud copy stays. Automatic sync is turned off. */
    fun signOut() {
        secrets.put(SYNC_PW, null)
        save(null)
    }

    suspend fun snapshots(): List<CloudSnapshot> = withContext(Dispatchers.IO) { client.listSnapshots(fresh()) }

    /** Encrypts the workspace with [password] and uploads it; keeps the newest [KEEP] snapshots. */
    suspend fun syncNow(password: CharArray, remember: Boolean): CloudSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            sessions.require(com.medinest.professional.core.model.Permission.MANAGE_BACKUP)
            val s = fresh()
            // The encrypted backup goes through a private temporary file, never into memory whole.
            val tmp = temp("upload")
            val snap = try {
                tmp.outputStream().use { out -> backups.createBackup(out, password) }
                client.uploadSnapshot(s, UUID.randomUUID().toString(), tmp, "${Build.MANUFACTURER} ${Build.MODEL}")
            } finally { tmp.delete() }
            runCatching { client.listSnapshots(s, 20).drop(KEEP).forEach { client.deleteSnapshot(s, it) } }
            secrets.put(LAST_SYNC, snap.createdAt.toString())
            secrets.put(SYNC_PW, if (remember) String(password) else null)
            _state.value = load()
            snap
        }
    }

    /**
     * Automatic sync: uploads only when it is on, someone with backup rights is signed in, and the last upload is
     * older than [MIN_GAP_MS]. Failures are silent here; the Cloud screen shows the last successful sync.
     */
    suspend fun autoSyncIfDue() {
        val pw = runCatching { secrets.get(SYNC_PW) }.getOrNull() ?: return
        if (session() == null) return
        if (sessions.current()?.has(com.medinest.professional.core.model.Permission.MANAGE_BACKUP) != true) return
        val last = _state.value.lastSyncAt
        if (last != null && System.currentTimeMillis() - last.toEpochMilli() < MIN_GAP_MS) return
        val chars = pw.toCharArray()
        try { syncNow(chars, remember = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
        } finally { chars.fill('\u0000') }
    }

    /** Downloads and installs a snapshot (newest by default). The app must restart afterwards, as for any restore. */
    suspend fun restore(password: CharArray, snapshot: CloudSnapshot? = null): BackupSummary = withContext(Dispatchers.IO) {
        // Same lock as syncing: an automatic upload can't run while the database is being replaced.
        mutex.withLock {
            val s = fresh()
            val snap = snapshot ?: client.listSnapshots(s, 1).firstOrNull() ?: throw CloudException("There is no cloud copy for this account yet. Sync from your other phone first.")
            val tmp = temp("download")
            try {
                client.downloadSnapshot(s, snap, tmp)
                tmp.inputStream().use { backups.restore(it, password) }
            } finally { tmp.delete() }
        }
    }

    /** Private, never-backed-up temporary file for one transfer. */
    private fun temp(name: String) = java.io.File(context.noBackupFilesDir, "cloud-$name.tmp").also { it.delete() }

    fun turnOffAutoSync() { secrets.put(SYNC_PW, null); _state.value = load() }

    private companion object {
        const val SESSION = "cloud_session"
        const val SYNC_PW = "cloud_sync_password"
        const val LAST_SYNC = "cloud_last_sync"
        const val KEEP = 3
        const val MIN_GAP_MS = 15 * 60 * 1000L
    }
}
