package com.medinest.professional.feature.security

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.cloud.DriveAuthStep
import com.medinest.professional.core.cloud.DriveBackupFile
import com.medinest.professional.core.cloud.GoogleDriveAuth
import com.medinest.professional.core.data.BackupSummary
import com.medinest.professional.core.data.DriveBackupRepository
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.security.BackupCrypto
import com.medinest.professional.feature.consultation.DATE_TIME
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DriveUi(
    val busy: String? = null,
    val error: String? = null,
    val info: String? = null,
    val files: List<DriveBackupFile>? = null,
    val restored: BackupSummary? = null,
)

@HiltViewModel
class DriveBackupViewModel @Inject constructor(
    private val repo: DriveBackupRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val email: StateFlow<String?> = repo.connectedEmail.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _ui = MutableStateFlow(DriveUi())
    val ui: StateFlow<DriveUi> = _ui.asStateFlow()

    private fun run(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = label, error = null, info = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(error = e.message ?: e.toFormError().message) }
        } finally { _ui.update { it.copy(busy = null) } }
    }

    fun fail(message: String) = _ui.update { it.copy(error = message, busy = null) }

    fun connectAndList(token: String) = run("Connecting to Google Drive…") {
        val a = repo.connect(token)
        _ui.update { it.copy(files = repo.list(token), info = "Connected as ${a.email}") }
    }

    fun refresh(token: String) = run("Loading Drive backups…") { _ui.update { it.copy(files = repo.list(token)) } }

    fun backup(token: String, password: CharArray) = run("Encrypting and uploading to Google Drive…") {
        try {
            val f = repo.backupNow(token, password)
            _ui.update { it.copy(info = "Backup saved to Google Drive: ${f.name}", files = repo.list(token)) }
        } finally { password.fill('\u0000') }
    }

    fun restore(token: String, fileId: String, password: CharArray) = run("Downloading and restoring backup…") {
        try {
            val s = repo.restore(token, fileId, password)
            _ui.update { it.copy(restored = s) }
        } finally { password.fill('\u0000') }
    }

    fun disconnect() = viewModelScope.launch { repo.disconnect(); _ui.value = DriveUi(info = "Google Drive disconnected on this device") }

    fun restartApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (intent != null) context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}

/**
 * Optional Google Drive backup. [allowBackup] is false on the first-launch screen, where only restoring makes sense.
 * Every Drive action asks Google for a fresh, short-lived token; the first time Google shows its account picker.
 */
@Composable
fun GoogleDrivePanel(allowBackup: Boolean, vm: DriveBackupViewModel = hiltViewModel()) {
    val email by vm.email.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingAction by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val action = pendingAction
        pendingAction = null
        if (result.resultCode == Activity.RESULT_OK && action != null) {
            runCatching { GoogleDriveAuth.tokenFrom(context, result.data) }.onSuccess(action).onFailure { vm.fail(it.message ?: "Google sign-in failed") }
        }
    }
    fun withToken(action: (String) -> Unit) {
        scope.launch {
            try {
                when (val step = GoogleDriveAuth.authorize(context)) {
                    is DriveAuthStep.Token -> action(step.accessToken)
                    is DriveAuthStep.NeedsUser -> {
                        pendingAction = action
                        launcher.launch(IntentSenderRequest.Builder(step.intent.intentSender).build())
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { vm.fail(e.message ?: "Google sign-in failed") }
        }
    }

    var pw by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var pwError by remember { mutableStateOf<String?>(null) }
    var restoreTarget by remember { mutableStateOf<DriveBackupFile?>(null) }

    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            SectionHeading(stringResource(if (allowBackup) R.string.drive_title else R.string.drive_restore_title))
            Text(stringResource(if (allowBackup) R.string.drive_explain else R.string.drive_restore_explain), style = MediNestTheme.typography.bodySmall)
            ui.busy?.let { StatusChip(it, ClinicalStatus.Info) }
            ui.error?.let { ErrorState(it) }
            ui.info?.let { StatusChip(it, ClinicalStatus.Healthy) }
            val connected = email
            if (connected == null) {
                MediNestButton(stringResource(R.string.drive_continue_google), { withToken(vm::connectAndList) }, Modifier.fillMaxWidth(), enabled = ui.busy == null)
                if (!allowBackup) Text(stringResource(R.string.drive_skip_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.drive_connected_as, connected), style = MediNestTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::disconnect, enabled = ui.busy == null) { Text(stringResource(R.string.drive_disconnect)) }
                }
                PasswordField(stringResource(R.string.backup_password), pw, { pw = it; pwError = null }, error = if (!allowBackup) pwError else null)
                if (allowBackup) {
                    PasswordField(stringResource(R.string.field_confirm_password), confirm, { confirm = it; pwError = null }, error = pwError)
                    MediNestButton(stringResource(R.string.drive_backup_now), {
                        val chars = pw.toCharArray()
                        pwError = BackupCrypto.validatePassword(chars) ?: if (pw != confirm) "Passwords do not match" else null
                        if (pwError != null) chars.fill('\u0000') else { pw = ""; confirm = ""; withToken { t -> vm.backup(t, chars) } }
                    }, Modifier.fillMaxWidth(), enabled = ui.busy == null)
                }
                MediNestButton(stringResource(R.string.drive_show_backups), { withToken(vm::refresh) }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, enabled = ui.busy == null)
                ui.files?.let { files ->
                    if (files.isEmpty()) Text(stringResource(R.string.drive_no_backups), style = MediNestTheme.typography.bodySmall)
                    files.forEach { f ->
                        NeuCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(DATE_TIME.format(f.modifiedAt), style = MediNestTheme.typography.titleSmall)
                                    Text("${f.sizeBytes / 1024} KB", style = MediNestTheme.typography.bodySmall)
                                }
                                TextButton(onClick = {
                                    if (pw.isEmpty()) pwError = "Enter the backup password first" else restoreTarget = f
                                }, enabled = ui.busy == null) { Text(stringResource(R.string.drive_restore)) }
                            }
                        }
                    }
                }
            }
        }
    }

    restoreTarget?.let { f ->
        GlassAlertDialog(
            onDismissRequest = { restoreTarget = null },
            title = { Text(stringResource(R.string.restore_title)) },
            text = { Text(stringResource(R.string.restore_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    restoreTarget = null
                    val chars = pw.toCharArray(); pw = ""
                    withToken { t -> vm.restore(t, f.id, chars) }
                }) { Text(stringResource(R.string.drive_restore)) }
            },
            dismissButton = { TextButton(onClick = { restoreTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    ui.restored?.let { s ->
        GlassAlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.restore_done)) },
            text = { Text(stringResource(R.string.restore_done_body, DATE_TIME.format(s.createdAt), s.patients, s.documents)) },
            confirmButton = { TextButton(onClick = vm::restartApp) { Text(stringResource(R.string.restart_now)) } },
        )
    }
}
