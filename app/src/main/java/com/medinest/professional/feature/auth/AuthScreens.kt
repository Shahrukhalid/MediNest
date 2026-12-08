package com.medinest.professional.feature.auth

import com.medinest.professional.feature.security.Biometrics
import com.medinest.professional.feature.security.findFragmentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.GradientBackground
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.model.WorkspaceMode
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.feature.staff.RolePicker

@Composable
private fun AuthFrame(content: @Composable () -> Unit) {
    GradientBackground(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(MediNestTheme.spacing.screenPadding),
            verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md),
        ) {
            com.medinest.professional.core.designsystem.component.BrandLockup(
                Modifier.fillMaxWidth().padding(top = MediNestTheme.spacing.lg),
                markSize = 76.dp,
            )
            Text(
                stringResource(R.string.tagline),
                style = MediNestTheme.clinicalType.supporting,
                color = MediNestTheme.scheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = MediNestTheme.spacing.sm),
            )
            content()
        }
    }
}

@Composable
private fun FormMessage(text: String?) {
    if (text != null) Text(text, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodyMedium)
}

@Composable
fun SetupScreen(viewModel: SetupViewModel = hiltViewModel()) {
    val f by viewModel.form.collectAsStateWithLifecycle()
    AuthFrame {
        when (f.mode) {
            null -> WorkspaceChooser { m -> viewModel.edit { copy(mode = m) } }
            else -> SetupDetails(f, viewModel)
        }
    }
}

@Composable
private fun WorkspaceChooser(onPick: (WorkspaceMode) -> Unit) {
    SectionHeading(stringResource(R.string.setup_choose_title))
    Text(stringResource(R.string.setup_choose_hint), style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.onSurfaceVariant)
    WorkspaceOption(stringResource(R.string.setup_mode_clinic), stringResource(R.string.setup_mode_clinic_desc)) { onPick(WorkspaceMode.CLINIC) }
    WorkspaceOption(stringResource(R.string.setup_mode_individual), stringResource(R.string.setup_mode_individual_desc)) { onPick(WorkspaceMode.INDIVIDUAL) }
    // A clean installation can start from an encrypted backup instead of a new setup.
    val backupVm: com.medinest.professional.feature.security.BackupViewModel = hiltViewModel()
    val bui by backupVm.ui.collectAsStateWithLifecycle()
    bui.busy?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
    bui.error?.let { FormMessage(it) }
    com.medinest.professional.feature.security.RestorePanel(backupVm, bui)
    com.medinest.professional.feature.security.RestartDialog(backupVm, bui)
    // Optional: people who backed up to Google Drive on another phone can restore here; everyone else just skips it.
    com.medinest.professional.feature.security.GoogleDrivePanel(allowBackup = false)
}

@Composable
private fun WorkspaceOption(title: String, description: String, onClick: () -> Unit) {
    NeuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
            Text(title, style = MediNestTheme.typography.titleMedium)
            Text(description, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SetupDetails(f: SetupForm, viewModel: SetupViewModel) {
    val individual = f.mode == WorkspaceMode.INDIVIDUAL
    fun err(field: String) = f.error?.takeIf { it.field == field }?.message
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            SectionHeading(stringResource(if (individual) R.string.setup_practice else R.string.setup_clinic))
            FormField(
                stringResource(if (individual) R.string.field_practice_name_optional else R.string.field_clinic_name),
                f.clinicName, { v -> viewModel.edit { copy(clinicName = v) } }, error = err("clinicName"), capitalization = KeyboardCapitalization.Words,
            )
            if (!individual) FormField(stringResource(R.string.field_address), f.address, { v -> viewModel.edit { copy(address = v) } }, singleLine = false)
            FormField(stringResource(R.string.field_phone), f.phone, { v -> viewModel.edit { copy(phone = v) } }, error = err("phone"), keyboardType = KeyboardType.Phone)
            FormField(stringResource(R.string.field_email), f.email, { v -> viewModel.edit { copy(email = v) } }, error = err("email"), keyboardType = KeyboardType.Email)
            if (!individual) FormField(stringResource(R.string.field_working_hours), f.workingHours, { v -> viewModel.edit { copy(workingHours = v) } })
            FormField(stringResource(R.string.field_timezone), f.timezone, { v -> viewModel.edit { copy(timezone = v) } }, error = err("timezone"))
        }
    }
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            SectionHeading(stringResource(if (individual) R.string.setup_your_account else R.string.setup_admin))
            Text(
                stringResource(if (individual) R.string.setup_individual_hint else R.string.setup_admin_hint),
                style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant,
            )
            FormField(stringResource(R.string.field_full_name), f.fullName, { v -> viewModel.edit { copy(fullName = v) } }, error = err("fullName"), capitalization = KeyboardCapitalization.Words)
            FormField(stringResource(R.string.field_username), f.username, { v -> viewModel.edit { copy(username = v) } }, error = err("username"))
            if (!individual) RolePicker(f.role) { r -> viewModel.edit { copy(role = r) } }
            PasswordField(stringResource(R.string.field_password), f.password, { v -> viewModel.edit { copy(password = v) } }, error = err("password"))
            PasswordField(stringResource(R.string.field_confirm_password), f.confirmPassword, { v -> viewModel.edit { copy(confirmPassword = v) } }, error = err("confirmPassword"))
        }
    }
    FormMessage(f.error?.takeIf { it.field == null }?.message)
    MediNestButton(
        if (f.saving) stringResource(R.string.saving) else stringResource(R.string.setup_finish),
        viewModel::submit, Modifier.fillMaxWidth(), enabled = !f.saving,
    )
    MediNestButton(
        stringResource(R.string.setup_change_type), { viewModel.edit { copy(mode = null) } }, Modifier.fillMaxWidth(),
        enabled = !f.saving, kind = com.medinest.professional.core.designsystem.component.ButtonKind.Secondary,
    )
}

@Composable
fun LoginScreen(viewModel: LoginViewModel = hiltViewModel()) {
    val f by viewModel.form.collectAsStateWithLifecycle()
    val offer by viewModel.biometricOffer.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val title = stringResource(R.string.biometric_unlock_title)
    val usePassword = stringResource(R.string.biometric_use_password)
    val canBio = offer && Biometrics.available(context)
    fun promptBio() {
        val activity = context.findFragmentActivity() ?: return
        Biometrics.prompt(activity, title, usePassword, viewModel::biometricSucceeded, viewModel::biometricFailed)
    }
    androidx.compose.runtime.LaunchedEffect(canBio) { if (canBio) promptBio() }
    AuthFrame {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                SectionHeading(stringResource(R.string.sign_in))
                FormField(stringResource(R.string.field_username), f.username, { v -> viewModel.edit { copy(username = v) } }, enabled = !f.busy)
                PasswordField(stringResource(R.string.field_password), f.password, { v -> viewModel.edit { copy(password = v) } })
                FormMessage(f.message)
            }
        }
        MediNestButton(
            if (f.busy) stringResource(R.string.signing_in) else stringResource(R.string.sign_in),
            viewModel::submit, Modifier.fillMaxWidth(), enabled = !f.busy,
        )
        if (canBio) MediNestButton(stringResource(R.string.biometric_unlock), { promptBio() }, Modifier.fillMaxWidth(), kind = com.medinest.professional.core.designsystem.component.ButtonKind.Secondary)
        Text(stringResource(R.string.forgot_password_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
}
