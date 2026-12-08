package com.medinest.professional.feature.security

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.BackupSummary
import com.medinest.professional.core.data.CloudState
import com.medinest.professional.core.data.CloudSyncRepository
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.security.BackupCrypto
import com.medinest.professional.feature.consultation.DATE_TIME
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CloudUi(val busy: String? = null, val error: String? = null, val info: String? = null, val restored: BackupSummary? = null)

@HiltViewModel
class CloudViewModel @Inject constructor(
    private val repo: CloudSyncRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val state: StateFlow<CloudState> = repo.state
    private val _ui = MutableStateFlow(CloudUi())
    val ui: StateFlow<CloudUi> = _ui.asStateFlow()

    private fun run(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = label, error = null, info = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            _ui.update { it.copy(error = e.message ?: e.toFormError().message) }
        } finally { _ui.update { it.copy(busy = null) } }
    }

    fun signIn(email: String, pw: String) = run("Signing in…") { repo.signIn(email, pw) }

    /**
     * "Continue with Google": Google's account sheet (Credential Manager) returns an ID token for the chosen account;
     * MediNest Cloud signs in with it, creating the cloud account the first time.
     */
    fun signInWithGoogle(activity: android.app.Activity) = run("Signing in with Google…") {
        val option = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
            .Builder(com.medinest.professional.BuildConfig.CLOUD_WEB_CLIENT_ID).build()
        val request = androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = try {
            androidx.credentials.CredentialManager.create(activity).getCredential(activity, request)
        } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
            throw com.medinest.professional.core.cloud.CloudException("Google sign-in was cancelled.")
        } catch (e: androidx.credentials.exceptions.NoCredentialException) {
            throw com.medinest.professional.core.cloud.CloudException("No Google account on this phone. Add one in Android Settings → Accounts, or use email and password.")
        } catch (e: androidx.credentials.exceptions.GetCredentialException) {
            throw com.medinest.professional.core.cloud.CloudException("Google sign-in failed: ${e.message ?: e.type}")
        }
        val c = result.credential
        if (c !is androidx.credentials.CustomCredential || c.type != com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw com.medinest.professional.core.cloud.CloudException("Google returned an unexpected sign-in type.")
        }
        val token = com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(c.data).idToken
        repo.signInWithGoogle(token)
    }
    fun signUp(email: String, pw: String) = run("Creating your account…") { repo.signUp(email, pw); _ui.update { it.copy(info = "Account created") } }
    fun reset(email: String) = run("Sending reset email…") { repo.resetPassword(email); _ui.update { it.copy(info = "Password reset email sent to $email") } }
    fun signOut() { repo.signOut(); _ui.value = CloudUi(info = "Signed out of MediNest Cloud on this phone") }
    fun turnOffAuto() = repo.turnOffAutoSync()

    fun sync(pw: CharArray, remember: Boolean) = run("Encrypting and uploading…") {
        try {
            val s = repo.syncNow(pw, remember)
            _ui.update { it.copy(info = "Synced: ${s.sizeBytes / 1024} KB, encrypted") }
        } finally { pw.fill('\u0000') }
    }

    fun restore(pw: CharArray) = run("Downloading and restoring…") {
        try { _ui.update { it.copy(restored = repo.restore(pw)) } } finally { pw.fill('\u0000') }
    }

    fun restartApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (intent != null) context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}

/**
 * MediNest Cloud panel. On the first-launch screen ([newPhone] = true) it signs in and restores the newest cloud
 * copy; in the app it syncs this phone's records up, optionally automatically.
 */
@Composable
fun CloudPanel(newPhone: Boolean, vm: CloudViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var email by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var enc by remember { mutableStateOf("") }
    var encConfirm by remember { mutableStateOf("") }
    var encError by remember { mutableStateOf<String?>(null) }
    var auto by remember(st.autoSync) { mutableStateOf(st.autoSync || !newPhone) }
    var confirmRestore by remember { mutableStateOf(false) }
    val idle = ui.busy == null

    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            SectionHeading(stringResource(if (newPhone) R.string.cloud_restore_title else R.string.cloud_title))
            Text(stringResource(if (newPhone) R.string.cloud_restore_explain else R.string.cloud_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            ui.busy?.let { StatusChip(it, ClinicalStatus.Info) }
            ui.error?.let { ErrorState(it) }
            ui.info?.let { StatusChip(it, ClinicalStatus.Healthy) }
            when {
                !st.configured -> StatusChip(stringResource(R.string.cloud_not_configured), ClinicalStatus.FollowUp)
                st.email == null -> {
                    val activity = androidx.compose.ui.platform.LocalContext.current.findFragmentActivity()
                    MediNestButton(
                        stringResource(R.string.cloud_google), { activity?.let(vm::signInWithGoogle) }, Modifier.fillMaxWidth(),
                        kind = ButtonKind.Secondary, enabled = idle && activity != null, icon = androidx.compose.material.icons.Icons.Filled.AccountCircle,
                    )
                    Text(stringResource(R.string.cloud_or_email), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    FormField(stringResource(R.string.field_email), email, { email = it }, keyboardType = KeyboardType.Email)
                    PasswordField(stringResource(R.string.cloud_account_password), pw, { pw = it })
                    MediNestButton(stringResource(R.string.cloud_sign_in), { vm.signIn(email, pw) }, Modifier.fillMaxWidth(), enabled = idle && email.isNotBlank() && pw.isNotEmpty())
                    if (!newPhone) MediNestButton(stringResource(R.string.cloud_create), { vm.signUp(email, pw) }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, enabled = idle && email.isNotBlank() && pw.length >= 8)
                    TextButton(onClick = { vm.reset(email) }, enabled = idle && email.isNotBlank()) { Text(stringResource(R.string.cloud_forgot)) }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.cloud_signed_in_as, st.email!!), style = MediNestTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::signOut, enabled = idle) { Text(stringResource(R.string.cloud_sign_out)) }
                    }
                    st.lastSyncAt?.let { Text(stringResource(R.string.cloud_last_sync, DATE_TIME.format(it)), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                    PasswordField(stringResource(R.string.cloud_encryption_password), enc, { enc = it; encError = null }, error = if (newPhone) encError else null)
                    if (newPhone) {
                        MediNestButton(stringResource(R.string.cloud_restore_now), {
                            if (enc.isEmpty()) encError = "Enter your encryption password" else confirmRestore = true
                        }, Modifier.fillMaxWidth(), enabled = idle)
                    } else {
                        if (st.lastSyncAt == null) PasswordField(stringResource(R.string.field_confirm_password), encConfirm, { encConfirm = it; encError = null }, error = encError)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.cloud_auto), style = MediNestTheme.typography.titleSmall)
                                Text(stringResource(R.string.cloud_auto_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            }
                            Switch(auto, { auto = it; if (!it) vm.turnOffAuto() })
                        }
                        MediNestButton(stringResource(R.string.cloud_sync_now), {
                            val chars = enc.toCharArray()
                            encError = BackupCrypto.validatePassword(chars) ?: if (st.lastSyncAt == null && enc != encConfirm) "Passwords do not match" else null
                            if (encError != null) chars.fill('\u0000') else { enc = ""; encConfirm = ""; vm.sync(chars, auto) }
                        }, Modifier.fillMaxWidth(), enabled = idle)
                        encError?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }
                    }
                    Text(stringResource(R.string.cloud_e2e_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
        }
    }

    if (confirmRestore) GlassAlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(stringResource(R.string.restore_title)) },
        text = { Text(stringResource(R.string.restore_warning)) },
        confirmButton = { TextButton(onClick = { confirmRestore = false; val c = enc.toCharArray(); enc = ""; vm.restore(c) }) { Text(stringResource(R.string.cloud_restore_now)) } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.cancel)) } },
    )
    ui.restored?.let { s ->
        GlassAlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.restore_done)) },
            text = { Text(stringResource(R.string.restore_done_body, DATE_TIME.format(s.createdAt), s.patients, s.documents)) },
            confirmButton = { TextButton(onClick = vm::restartApp) { Text(stringResource(R.string.restart_now)) } },
        )
    }
}

/** Starts an automatic cloud sync when the app goes to the background (if turned on and due). */
@HiltViewModel
class CloudAutoSyncViewModel @Inject constructor(private val repo: CloudSyncRepository) : ViewModel() {
    fun onBackground() { viewModelScope.launch { repo.autoSyncIfDue() } }
}
