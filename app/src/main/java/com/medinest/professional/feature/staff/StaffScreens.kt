package com.medinest.professional.feature.staff

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.Checkbox
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole

@Composable
fun roleLabel(role: StaffRole): String = stringResource(
    when (role) {
        StaffRole.ADMINISTRATOR -> R.string.role_administrator
        StaffRole.DOCTOR -> R.string.role_doctor
        StaffRole.NURSE -> R.string.role_nurse
        StaffRole.MEDICAL_ASSISTANT -> R.string.role_medical_assistant
        StaffRole.RECEPTIONIST -> R.string.role_receptionist
    },
)

@Composable
fun RolePicker(selected: StaffRole, onSelect: (StaffRole) -> Unit) {
    Column {
        Text(stringResource(R.string.field_role), style = MediNestTheme.clinicalType.fieldLabel)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            StaffRole.entries.forEach { r ->
                FilterChip(selected = r == selected, onClick = { onSelect(r) }, label = { Text(roleLabel(r)) })
            }
        }
    }
}

@Composable
fun StaffScreen(viewModel: StaffViewModel = hiltViewModel()) {
    val list by viewModel.list.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var resetTarget by remember { mutableStateOf<StaffMember?>(null) }
    val s = MediNestTheme.spacing

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = s.screenPadding),
        verticalArrangement = Arrangement.spacedBy(s.md),
    ) {
        item { Text(stringResource(R.string.staff_title), style = MediNestTheme.clinicalType.pageTitle, modifier = Modifier.padding(top = s.screenPadding)) }
        if (message != null) item {
            message?.let { StatusChip(it, ClinicalStatus.Info) }
            TextButton(onClick = viewModel::dismissMessage) { Text(stringResource(R.string.dismiss)) }
        }
        item { AddStaffCard(form, viewModel) }
        when (val st = list) {
            StaffListState.Loading -> item { SkeletonBlock() }
            is StaffListState.Error -> item { ErrorState(st.message) }
            is StaffListState.Ready ->
                if (st.members.isEmpty()) item { EmptyState(stringResource(R.string.staff_empty), "") }
                else items(st.members, key = { it.id }) { m ->
                    StaffRow(m, isSelf = m.id == st.selfId, onToggle = { viewModel.setActive(m, it) }, onReset = { resetTarget = m })
                }
        }
        item { Spacer(Modifier.height(s.xl)) }
    }

    resetTarget?.let { target ->
        var pw by remember(target.id) { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { resetTarget = null },
            title = { Text(stringResource(R.string.reset_password_for, target.fullName)) },
            text = { PasswordField(stringResource(R.string.field_new_password), pw, { pw = it }) },
            confirmButton = {
                TextButton(onClick = { viewModel.resetPassword(target, pw); resetTarget = null }) { Text(stringResource(R.string.reset)) }
            },
            dismissButton = { TextButton(onClick = { resetTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AddStaffCard(f: NewStaffForm, vm: StaffViewModel) {
    fun err(field: String) = f.error?.takeIf { it.field == field }?.message
    if (!f.open) {
        MediNestButton(stringResource(R.string.add_staff), { vm.editForm { copy(open = true) } }, Modifier.fillMaxWidth())
        return
    }
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            SectionHeading(stringResource(R.string.add_staff))
            FormField(stringResource(R.string.field_full_name), f.fullName, { v -> vm.editForm { copy(fullName = v) } }, error = err("fullName"), capitalization = KeyboardCapitalization.Words)
            FormField(stringResource(R.string.field_username), f.username, { v -> vm.editForm { copy(username = v) } }, error = err("username"), keyboardType = KeyboardType.Ascii)
            PasswordField(stringResource(R.string.field_temp_password), f.password, { v -> vm.editForm { copy(password = v) } }, error = err("password"))
            RolePicker(f.role) { r -> vm.editForm { copy(role = r) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(f.isAdministrator, { v -> vm.editForm { copy(isAdministrator = v) } })
                Text(stringResource(R.string.grant_admin))
            }
            f.error?.takeIf { it.field == null }?.let { Text(it.message, color = MediNestTheme.scheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                MediNestButton(stringResource(R.string.cancel), { vm.editForm { NewStaffForm() } }, kind = ButtonKind.Secondary)
                MediNestButton(stringResource(R.string.create_account), vm::create, enabled = !f.saving)
            }
        }
    }
}

@Composable
private fun StaffRow(m: StaffMember, isSelf: Boolean, onToggle: (Boolean) -> Unit, onReset: () -> Unit) {
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.fullName, style = MediNestTheme.clinicalType.patientName)
                Text("@${m.username} · ${roleLabel(m.role)}${if (m.isAdministrator) " · " + stringResource(R.string.admin_rights) else ""}",
                    style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            Switch(checked = m.isActive, onCheckedChange = onToggle, enabled = !isSelf)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            StatusChip(
                stringResource(if (m.isActive) R.string.status_active else R.string.status_inactive),
                if (m.isActive) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
            )
            TextButton(onClick = onReset) { Text(stringResource(R.string.reset_password)) }
        }
    }
}

@Composable
fun ClinicSettingsScreen(viewModel: ClinicViewModel = hiltViewModel()) {
    val f by viewModel.form.collectAsStateWithLifecycle()
    val c = f.clinic
    fun err(field: String) = f.error?.takeIf { it.field == field }?.message
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MediNestTheme.spacing.screenPadding),
        verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm),
    ) {
        Text(stringResource(R.string.clinic_title), style = MediNestTheme.clinicalType.pageTitle)
        if (c == null) {
            SkeletonBlock()
        } else {
        val ro = !f.canEdit
        ClinicLogoSection()
        FormField(stringResource(R.string.field_clinic_name), c.name, { v -> viewModel.edit { copy(name = v) } }, error = err("clinicName"), enabled = !ro)
        FormField(stringResource(R.string.field_address), c.address.orEmpty(), { v -> viewModel.edit { copy(address = v) } }, singleLine = false, enabled = !ro)
        FormField(stringResource(R.string.field_phone), c.phone.orEmpty(), { v -> viewModel.edit { copy(phone = v) } }, error = err("phone"), keyboardType = KeyboardType.Phone, enabled = !ro)
        FormField(stringResource(R.string.field_email), c.email.orEmpty(), { v -> viewModel.edit { copy(email = v) } }, error = err("email"), keyboardType = KeyboardType.Email, enabled = !ro)
        FormField(stringResource(R.string.field_working_hours), c.workingHours.orEmpty(), { v -> viewModel.edit { copy(workingHours = v) } }, enabled = !ro)
        com.medinest.professional.core.designsystem.component.TimeZoneField(c.timezone, { v -> viewModel.edit { copy(timezone = v) } }, error = err("timezone"), enabled = !ro)
        FormField(stringResource(R.string.field_practitioner_info), c.practitionerInfo.orEmpty(), { v -> viewModel.edit { copy(practitionerInfo = v) } }, singleLine = false, enabled = !ro)
        f.error?.takeIf { it.field == null }?.let { Text(it.message, color = MediNestTheme.scheme.error) }
        com.medinest.professional.core.designsystem.component.SavedConfirmation(f.saved, stringResource(R.string.saved))
        if (f.canEdit) MediNestButton(stringResource(R.string.save), viewModel::save, Modifier.fillMaxWidth(), enabled = !f.saving)
        }
    }
}
