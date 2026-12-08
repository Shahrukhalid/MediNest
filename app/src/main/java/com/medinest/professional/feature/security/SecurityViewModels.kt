package com.medinest.professional.feature.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AuditEntry
import com.medinest.professional.core.data.AuditRepository
import com.medinest.professional.core.data.BackupRepository
import com.medinest.professional.core.data.BackupSummary
import com.medinest.professional.core.data.InteropRepository
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.BackupCrypto
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

data class BackupUi(
    val busy: String? = null,
    val error: String? = null,
    val info: String? = null,
    val restored: BackupSummary? = null,
    val canRestore: Boolean = false,
)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backups: BackupRepository,
    private val interop: InteropRepository,
    sessions: SessionManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val canBackup = sessions.current()?.has(Permission.MANAGE_BACKUP) == true
    private val _ui = MutableStateFlow(BackupUi())
    val ui: StateFlow<BackupUi> = _ui.asStateFlow()

    /** Password held until the user picks a destination/source file. */
    private var pending: CharArray? = null

    init { viewModelScope.launch { _ui.update { it.copy(canRestore = runCatching { backups.canRestore() }.getOrDefault(false)) } } }

    fun validate(password: String, confirm: String?): String? =
        BackupCrypto.validatePassword(password.toCharArray()) ?: if (confirm != null && confirm != password) "Passwords do not match" else null

    fun hold(password: String) { pending?.fill('\u0000'); pending = password.toCharArray() }
    fun dismiss() = _ui.update { it.copy(error = null, info = null) }

    override fun onCleared() {
        pending?.fill('\u0000')
        pending = null
        super.onCleared()
    }

    private fun run(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = label, error = null, info = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(error = if (e is IOException) e.message ?: "File error" else e.toFormError().message) }
        } finally {
            pending?.fill('\u0000'); pending = null
            _ui.update { it.copy(busy = null) }
        }
    }

    fun createBackup(uri: Uri) = run("Creating encrypted backup…") {
        val pw = pending ?: throw IOException("Enter the backup password again")
        val s = withContext(Dispatchers.IO) {
            (context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open the file")).use { backups.createBackup(it, pw) }
        }
        _ui.update { it.copy(info = "Backup saved: ${s.patients} patients, ${s.documents} documents. Keep the password safe — it cannot be recovered.") }
    }

    fun restore(uri: Uri) = run("Verifying and restoring backup…") {
        val pw = pending ?: throw IOException("Enter the backup password again")
        val s = withContext(Dispatchers.IO) {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the file")).use { backups.restore(it, pw) }
        }
        _ui.update { it.copy(restored = s) }
    }

    /** Patient list as CSV inside an AES-256 password-protected ZIP. The password is held in [pending] and cleared by [run]. */
    fun exportCsv(uri: Uri, entryName: String) = run("Exporting…") {
        val pw = pending ?: throw IOException("Enter the export password again")
        val csv = interop.patientsCsv()
        withContext(Dispatchers.IO) {
            (context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open the file")).use {
                com.medinest.professional.core.files.ProtectedExport.write(it, entryName, csv.toByteArray(), pw)
            }
        }
        _ui.update { it.copy(info = "Patient list exported as a password-protected ZIP") }
    }

    fun holdChars(password: CharArray) { pending?.fill('\u0000'); pending = password }
    fun clearHeld() { pending?.fill('\u0000'); pending = null }

    fun rotateDatabaseKey() = run("Rotating local SQLCipher key…") {
        backups.rotateDatabaseKey()
        _ui.update { it.copy(info = "Local SQLCipher encryption key rotated and audited.") }
    }

    /** The database was replaced; restart the process so every component reopens it. */
    fun restartApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        intent?.let(context::startActivity)
        Runtime.getRuntime().exit(0)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AuditLogViewModel @Inject constructor(private val repo: AuditRepository) : ViewModel() {
    private val filter = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = filter.asStateFlow()
    private val _actions = MutableStateFlow<List<String>>(emptyList())
    val actions: StateFlow<List<String>> = _actions.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val entries: StateFlow<List<AuditEntry>?> = filter.flatMapLatest { repo.observe(it) }
        .catch { _error.value = it.toFormError().message; emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init { viewModelScope.launch { runCatching { _actions.value = repo.actions() } } }

    fun select(action: String?) { filter.value = action }

    private val _integrity = MutableStateFlow<AuditRepository.Integrity?>(null)
    val integrity: StateFlow<AuditRepository.Integrity?> = _integrity.asStateFlow()
    fun verify() = viewModelScope.launch { _integrity.value = runCatching { repo.verify() }.getOrNull() }
}
