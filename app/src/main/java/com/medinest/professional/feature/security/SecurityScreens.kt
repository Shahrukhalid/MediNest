package com.medinest.professional.feature.security

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.feature.consultation.DATE_TIME
import java.time.LocalDate

@Composable
fun BackupScreen(vm: BackupViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var pw by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var pwError by remember { mutableStateOf<String?>(null) }
    var confirmRotate by remember { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(vm::createBackup) }
    val csvEntry = remember { "medinest-patients-${LocalDate.now()}.csv" }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(com.medinest.professional.core.files.ProtectedExport.MIME)) { uri ->
        if (uri != null) vm.exportCsv(uri, csvEntry) else vm.clearHeld()
    }
    var csvPassword by remember { mutableStateOf(false) }
    if (csvPassword) ExportPasswordDialog(
        onConfirm = { chars -> vm.holdChars(chars); csvPassword = false; csv.launch(com.medinest.professional.core.files.ProtectedExport.fileName(csvEntry)) },
        onDismiss = { csvPassword = false },
    )

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.backup_title), style = MediNestTheme.clinicalType.pageTitle)
        ui.busy?.let { StatusChip(it, ClinicalStatus.Info); SkeletonBlock() }
        ui.error?.let { ErrorState(it) }
        ui.info?.let { StatusChip(it, ClinicalStatus.Healthy) }
        if (!vm.canBackup) ErrorState(stringResource(R.string.backup_no_permission))
        if (vm.canBackup) {
            GlassPanel(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.backup_create))
                Text(stringResource(R.string.backup_explain), style = MediNestTheme.typography.bodySmall)
                PasswordField(stringResource(R.string.backup_password), pw, { pw = it; pwError = null })
                PasswordField(stringResource(R.string.field_confirm_password), confirm, { confirm = it; pwError = null }, error = pwError)
                MediNestButton(stringResource(R.string.backup_create), {
                    pwError = vm.validate(pw, confirm)
                    if (pwError == null) { vm.hold(pw); pw = ""; confirm = ""; create.launch("medinest-backup-${LocalDate.now()}.mnbackup") }
                }, enabled = ui.busy == null, modifier = Modifier.padding(top = sp.sm))
            }
            RestorePanel(vm, ui)
            CloudPanel(newPhone = false)
            GoogleDrivePanel(allowBackup = true)
            NeuCard(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.export_title))
                Text(stringResource(R.string.export_explain), style = MediNestTheme.typography.bodySmall)
                MediNestButton(stringResource(R.string.export_patients_csv), { csvPassword = true }, kind = ButtonKind.Secondary, enabled = ui.busy == null)
            }
            NeuCard(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.rotate_db_key_title))
                Text(stringResource(R.string.rotate_db_key_body), style = MediNestTheme.typography.bodySmall)
                MediNestButton(stringResource(R.string.rotate_db_key_action), { confirmRotate = true }, kind = ButtonKind.Secondary, enabled = ui.busy == null)
            }
        }
    }
    if (confirmRotate) GlassAlertDialog(
        onDismissRequest = { confirmRotate = false },
        title = { Text(stringResource(R.string.rotate_db_key_title)) },
        text = { Text(stringResource(R.string.rotate_db_key_body)) },
        confirmButton = { TextButton(onClick = { confirmRotate = false; vm.rotateDatabaseKey() }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { confirmRotate = false }) { Text(stringResource(R.string.cancel)) } },
    )
    RestartDialog(vm, ui)
}

/** Restore panel, also shown on the first-run setup screen of a clean installation. */
@Composable
fun RestorePanel(vm: BackupViewModel, ui: BackupUi) {
    var pw by remember { mutableStateOf("") }
    var confirmReplace by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restore) }
    if (ui.canRestore) GlassPanel(Modifier.fillMaxWidth()) {
        SectionHeading(stringResource(R.string.restore_title))
        Text(stringResource(R.string.restore_explain), style = MediNestTheme.typography.bodySmall)
        PasswordField(stringResource(R.string.backup_password), pw, { pw = it })
        MediNestButton(stringResource(R.string.restore_choose), { confirmReplace = true }, kind = ButtonKind.Critical, enabled = ui.busy == null && pw.isNotEmpty())
    }
    if (confirmReplace) GlassAlertDialog(
        onDismissRequest = { confirmReplace = false },
        title = { Text(stringResource(R.string.restore_title)) },
        text = { Text(stringResource(R.string.restore_warning)) },
        confirmButton = { TextButton(onClick = { confirmReplace = false; vm.hold(pw); pw = ""; open.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.restore_choose)) } },
        dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun RestartDialog(vm: BackupViewModel, ui: BackupUi) {
    val s = ui.restored
    if (s != null) GlassAlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.restore_done)) },
        text = { Text(stringResource(R.string.restore_done_body, DATE_TIME.format(s.createdAt), s.patients, s.documents)) },
        confirmButton = { TextButton(onClick = vm::restartApp) { Text(stringResource(R.string.restart_now)) } },
    )
}

@Composable
fun AuditLogScreen(vm: AuditLogViewModel = hiltViewModel()) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val actions by vm.actions.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Text(stringResource(R.string.audit_title), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.audit_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        val integrity by vm.integrity.collectAsStateWithLifecycle()
        MediNestButton(stringResource(R.string.audit_verify), vm::verify, kind = ButtonKind.Secondary)
        integrity?.let { i ->
            if (i.ok) StatusChip(stringResource(R.string.audit_integrity_ok, i.checked), ClinicalStatus.Healthy)
            else ErrorState(stringResource(R.string.audit_integrity_broken, i.brokenAt?.let { DATE_TIME.format(it) } ?: "—"))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected == null, { vm.select(null) }, { Text(stringResource(R.string.all)) })
            actions.forEach { a -> FilterChip(selected == a, { vm.select(a) }, { Text(a.lowercase().replace('_', ' ')) }) }
        }
        error?.let { ErrorState(it) }
        val list = entries
        if (list == null) SkeletonBlock()
        else if (list.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else list.forEach { e ->
            NeuCard(Modifier.fillMaxWidth()) {
                Text(e.action.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }, style = MediNestTheme.typography.titleSmall)
                Text("${e.actorName ?: stringResource(R.string.audit_system)} · ${e.entityType}${e.entityId?.let { " ${it.take(8)}" } ?: ""}",
                    style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                Text(DATE_TIME.format(e.at), style = MediNestTheme.typography.labelSmall)
            }
        }
    }
}
