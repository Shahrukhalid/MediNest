package com.medinest.professional.feature.settings

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import com.medinest.professional.feature.security.findFragmentActivity
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ThemeMode
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.feature.staff.roleLabel
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

@Composable
fun SettingsScreen(
    session: Session,
    openClinic: () -> Unit,
    openStaff: () -> Unit,
    openCatalog: () -> Unit,
    openAiSettings: () -> Unit,
    openReference: () -> Unit,
    openBackup: () -> Unit,
    openAudit: () -> Unit,
    openArchived: () -> Unit,
    openInfo: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val mode by viewModel.themeMode.collectAsStateWithLifecycle()
    val workspace by viewModel.workspaceMode.collectAsStateWithLifecycle()
    val individual = workspace != com.medinest.professional.core.model.WorkspaceMode.CLINIC
    val bio by viewModel.biometricUnlock.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val bioAvailable = remember { com.medinest.professional.feature.security.Biometrics.available(context) }
    var bioError by remember { mutableStateOf<String?>(null) }
    val bioTitle = stringResource(R.string.biometric_enable_title)
    val cancelText = stringResource(R.string.cancel)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MediNestTheme.spacing.screenPadding),
        verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md),
    ) {
        Text(stringResource(R.string.nav_settings), style = MediNestTheme.clinicalType.pageTitle)
        NeuCard(Modifier.fillMaxWidth()) {
            Text(session.displayName, style = MediNestTheme.clinicalType.patientName)
            Text(
                "@${session.username} · ${roleLabel(session.role)}" +
                    if (session.isAdministrator) " · " + stringResource(R.string.admin_rights) else "",
                style = MediNestTheme.typography.bodySmall,
                color = MediNestTheme.scheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = MediNestTheme.spacing.md), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                MediNestButton(stringResource(R.string.lock_now), viewModel::lockNow, kind = ButtonKind.Secondary)
                MediNestButton(stringResource(R.string.sign_out), viewModel::signOut, kind = ButtonKind.Critical)
            }
        }
        SectionHeading(stringResource(R.string.clinic_section))
        NeuCard(Modifier.fillMaxWidth(), onClick = openClinic) {
            Text(stringResource(R.string.clinic_title), style = MediNestTheme.typography.titleMedium)
        }
        if (session.has(Permission.PRESCRIBE) || session.has(Permission.MANAGE_CLINIC)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openCatalog) {
                Text(stringResource(R.string.medicine_catalog), style = MediNestTheme.typography.titleMedium)
            }
        }
        if (session.has(Permission.MANAGE_CLINIC) || session.has(Permission.PRESCRIBE) || session.has(Permission.VIEW_CLINICAL_NOTES)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openReference) {
                Text(stringResource(R.string.reference_title), style = MediNestTheme.typography.titleMedium)
                Text(stringResource(R.string.reference_settings_hint), style = MediNestTheme.typography.bodySmall)
            }
        }
        if (session.has(Permission.CONFIGURE_AI) || session.has(Permission.USE_AI)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openAiSettings) {
                Text(stringResource(R.string.ai_settings), style = MediNestTheme.typography.titleMedium)
            }
        }
        if (session.has(Permission.MANAGE_STAFF) && !individual) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openStaff) {
                Text(stringResource(R.string.staff_title), style = MediNestTheme.typography.titleMedium)
            }
        }
        if (session.has(Permission.MANAGE_CLINIC)) {
            NeuCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.workspace_title), style = MediNestTheme.typography.titleMedium)
                Text(
                    stringResource(when (workspace) { com.medinest.professional.core.model.WorkspaceMode.CLINIC -> R.string.workspace_clinic_status; com.medinest.professional.core.model.WorkspaceMode.INDIVIDUAL -> R.string.workspace_individual_status; com.medinest.professional.core.model.WorkspaceMode.FAMILY -> R.string.workspace_family_status }),
                    style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                    listOf(com.medinest.professional.core.model.WorkspaceMode.CLINIC to R.string.workspace_short_clinic, com.medinest.professional.core.model.WorkspaceMode.INDIVIDUAL to R.string.workspace_short_doctor, com.medinest.professional.core.model.WorkspaceMode.FAMILY to R.string.workspace_short_family).forEach { (m, label) ->
                        com.medinest.professional.core.designsystem.component.FilterChip(workspace == m, { viewModel.setWorkspaceMode(m) }, { Text(stringResource(label)) })
                    }
                }
            }
        }
        if (session.has(Permission.MANAGE_CLINIC)) {
            val country by viewModel.country.collectAsStateWithLifecycle()
            val clinic by viewModel.clinic.collectAsStateWithLifecycle()
            NeuCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.region_title), style = MediNestTheme.typography.titleMedium)
                Text(stringResource(R.string.region_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.medinest.professional.core.designsystem.component.CountryField(country, viewModel::setCountry)
                    clinic?.let { c -> com.medinest.professional.core.designsystem.component.TimeZoneField(c.timezone, viewModel::setTimezone) }
                }
            }
        }
        // MediNest follows the phone's animation setting; when the phone turns animations off, say so here.
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val motionOff = androidx.compose.runtime.remember {
            runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
        }
        if (motionOff) NeuCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.motion_off_title), style = MediNestTheme.typography.titleMedium)
            Text(stringResource(R.string.motion_off_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            androidx.compose.material3.TextButton(onClick = {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text(stringResource(R.string.motion_off_open)) }
        }
        SectionHeading(stringResource(R.string.security_section))
        NeuCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.biometric_unlock), style = MediNestTheme.typography.titleMedium)
                    Text(stringResource(if (bioAvailable) R.string.biometric_hint else R.string.biometric_unavailable), style = MediNestTheme.typography.bodySmall)
                }
                androidx.compose.material3.Switch(bio, { on ->
                    bioError = null
                    if (!on) viewModel.setBiometric(false)
                    else context.findFragmentActivity()?.let { a ->
                        com.medinest.professional.feature.security.Biometrics.prompt(a, bioTitle, cancelText, { viewModel.setBiometric(true) }, { bioError = it })
                    }
                }, enabled = bioAvailable || bio)
            }
            bioError?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }
        }
        if (session.has(Permission.MANAGE_BACKUP)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openBackup) {
                Text(stringResource(R.string.backup_title), style = MediNestTheme.typography.titleMedium)
                Text(stringResource(R.string.backup_settings_hint), style = MediNestTheme.typography.bodySmall)
            }
        }
        if (session.has(Permission.VIEW_AUDIT_LOG)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openAudit) {
                Text(stringResource(R.string.audit_title), style = MediNestTheme.typography.titleMedium)
            }
        }
        if (session.has(Permission.MANAGE_CLINIC)) {
            NeuCard(Modifier.fillMaxWidth(), onClick = openArchived) {
                Text(stringResource(R.string.archived_patients), style = MediNestTheme.typography.titleMedium)
            }
        }
        SectionHeading(stringResource(R.string.notifications_section))
        NeuCard(Modifier.fillMaxWidth(), onClick = {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }) {
            Text(stringResource(R.string.notification_settings), style = MediNestTheme.typography.titleMedium)
            Text(stringResource(R.string.notification_settings_hint), style = MediNestTheme.typography.bodySmall)
        }
        SectionHeading(stringResource(R.string.settings_theme))
        NeuCard(Modifier.fillMaxWidth()) {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = MediNestTheme.spacing.minTouchTarget)
                            .selectable(option == mode, role = Role.RadioButton) { viewModel.onThemeSelected(option) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == mode, onClick = null)
                        Text(stringResource(option.labelRes()), Modifier.padding(start = MediNestTheme.spacing.md))
                    }
                }
            }
        }
        SectionHeading(stringResource(R.string.accent_title))
        val accent by viewModel.accent.collectAsStateWithLifecycle()
        com.medinest.professional.core.model.AccentTheme.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                row.forEach { a -> AccentSwatch(a, a == accent, Modifier.weight(1f)) { viewModel.onAccentSelected(a) } }
            }
        }
        SectionHeading(stringResource(R.string.about_section))
        AboutLinks(openInfo)
    }
}

@Composable
private fun AccentSwatch(a: com.medinest.professional.core.model.AccentTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (_, label) = when (a) {
        com.medinest.professional.core.model.AccentTheme.EMERALD -> androidx.compose.ui.graphics.Color(0xFF17A89A) to R.string.accent_emerald
        com.medinest.professional.core.model.AccentTheme.MEDICAL_BLUE -> androidx.compose.ui.graphics.Color(0xFF1E7BE0) to R.string.accent_blue
        com.medinest.professional.core.model.AccentTheme.OCEAN -> androidx.compose.ui.graphics.Color(0xFF0B7FA6) to R.string.accent_ocean
        com.medinest.professional.core.model.AccentTheme.ROSE_PINK -> androidx.compose.ui.graphics.Color(0xFFC72C67) to R.string.accent_pink
        com.medinest.professional.core.model.AccentTheme.ROYAL_PURPLE -> androidx.compose.ui.graphics.Color(0xFF6D4FD8) to R.string.accent_purple
        com.medinest.professional.core.model.AccentTheme.SUNSET_ORANGE -> androidx.compose.ui.graphics.Color(0xFFE5622E) to R.string.accent_orange
    }
    NeuCard(modifier.selectable(selected, role = Role.RadioButton, onClick = onClick), onClick = null) {
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth().heightIn(min = 28.dp).background(androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.accentPalette(a).let { listOf(it.heroStart, it.heroEnd) }), MediNestTheme.shapes.small)
                .then(if (selected) Modifier.border(3.dp, MediNestTheme.scheme.onBackground, MediNestTheme.shapes.small) else Modifier),
        )
        Text(stringResource(label), style = MediNestTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun AboutLinks(openInfo: (String) -> Unit) {
    listOf("about" to R.string.about_title, "privacy" to R.string.privacy_title, "terms" to R.string.terms_title).forEach { (page, label) ->
        NeuCard(Modifier.fillMaxWidth(), onClick = { openInfo(page) }) { Text(stringResource(label), style = MediNestTheme.typography.titleMedium) }
    }
}

private fun ThemeMode.labelRes() = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}
