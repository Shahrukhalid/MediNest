package com.medinest.professional.feature.patients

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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.BloodGroup
import com.medinest.professional.core.model.DuplicateCandidate
import com.medinest.professional.core.model.DuplicateReason
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.model.Sex
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientFormScreen(onSaved: (String) -> Unit, onCancel: () -> Unit, viewModel: PatientFormViewModel = hiltViewModel()) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(st.savedPatientId) { st.savedPatientId?.let(onSaved) }
    val d = st.draft
    fun err(f: String) = st.error?.takeIf { it.field == f }?.message
    var showDate by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding),
        verticalArrangement = Arrangement.spacedBy(sp.md),
    ) {
        Text(stringResource(if (st.patientId == null) R.string.register_patient else R.string.edit_patient), style = MediNestTheme.clinicalType.pageTitle)
        if (st.loading) { SkeletonBlock(); SkeletonBlock() } else {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    SectionHeading(stringResource(R.string.section_identity))
                    FormField(stringResource(R.string.field_full_name), d.fullName, { v -> viewModel.edit { copy(fullName = v) } }, error = err("fullName"), capitalization = KeyboardCapitalization.Words)
                    OutlinedButton(onClick = { showDate = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            d.dateOfBirth?.let { "${stringResource(R.string.field_dob)}: ${it.format(DATE)} (${PatientAge.describe(it, LocalDate.now())})" }
                                ?: stringResource(R.string.choose_dob),
                        )
                    }
                    err("dateOfBirth")?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }
                    ChipRow(stringResource(R.string.field_sex), Sex.entries, d.sex, { sexLabel(it) }) { v -> viewModel.edit { copy(sex = v) } }
                    ChipRow(stringResource(R.string.field_blood_group), listOf<BloodGroup?>(null) + BloodGroup.entries, d.bloodGroup, { it?.label ?: stringResource(R.string.unknown) }) { v -> viewModel.edit { copy(bloodGroup = v) } }
                }
            }
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    SectionHeading(stringResource(R.string.section_contact))
                    FormField(stringResource(R.string.field_phone), d.phone, { v -> viewModel.edit { copy(phone = v) } }, error = err("phone"), keyboardType = KeyboardType.Phone)
                    FormField(stringResource(R.string.field_email), d.email, { v -> viewModel.edit { copy(email = v) } }, error = err("email"), keyboardType = KeyboardType.Email)
                    FormField(stringResource(R.string.field_address), d.address, { v -> viewModel.edit { copy(address = v) } }, singleLine = false)
                    SectionHeading(stringResource(R.string.emergency_contact))
                    val c = d.emergencyContact
                    FormField(stringResource(R.string.field_full_name), c?.name.orEmpty(), { v -> viewModel.editContact { copy(name = v) } }, error = err("contactName"), capitalization = KeyboardCapitalization.Words)
                    FormField(stringResource(R.string.field_relationship), c?.relationship.orEmpty(), { v -> viewModel.editContact { copy(relationship = v) } })
                    FormField(stringResource(R.string.field_phone), c?.phone.orEmpty(), { v -> viewModel.editContact { copy(phone = v) } }, error = err("contactPhone"), keyboardType = KeyboardType.Phone)
                }
            }
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    SectionHeading(stringResource(R.string.section_care))
                    if (st.doctors.isNotEmpty()) {
                        ChipRow(stringResource(R.string.field_responsible), listOf<String?>(null) + st.doctors.map { it.id }, d.responsibleStaffId,
                            { id -> st.doctors.firstOrNull { it.id == id }?.name ?: stringResource(R.string.unassigned) }) { v -> viewModel.edit { copy(responsibleStaffId = v) } }
                    }
                    err("responsible")?.let { Text(it, color = MediNestTheme.scheme.error) }
                    FormField(
                        stringResource(R.string.field_gestational_age_weeks),
                        d.gestationalAgeWeeks?.toString().orEmpty(),
                        { v ->
                            val clean = v.filter(Char::isDigit).take(2)
                            viewModel.edit { copy(gestationalAgeWeeks = clean.toIntOrNull()) }
                        },
                        error = err("gestationalAgeWeeks"),
                        keyboardType = KeyboardType.Number,
                    )
                    FormField(stringResource(R.string.field_notes), d.notes, { v -> viewModel.edit { copy(notes = v) } }, singleLine = false)
                }
            }
            st.error?.takeIf { it.field == null }?.let { Text(it.message, color = MediNestTheme.scheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                MediNestButton(
                    stringResource(if (st.saving) R.string.saving else R.string.save),
                    { viewModel.submit() }, Modifier.weight(1f), enabled = !st.saving,
                )
            }
        }
    }

    if (showDate) {
        val today = LocalDate.now()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = d.dateOfBirth?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                override fun isSelectableYear(year: Int) = year <= today.year && year >= today.year - 130
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms -> viewModel.edit { copy(dateOfBirth = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) } }
                    showDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }

    if (st.duplicates.isNotEmpty()) DuplicateDialog(st.duplicates, onConfirm = { viewModel.submit(confirmedNotDuplicate = true) }, onDismiss = viewModel::dismissDuplicates)
}

@Composable
private fun <T> ChipRow(label: String, options: List<T>, selected: T, text: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(label, style = MediNestTheme.clinicalType.fieldLabel)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(text(o)) }) }
        }
    }
}

@Composable
private fun DuplicateDialog(candidates: List<DuplicateCandidate>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.possible_duplicates)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                Text(stringResource(R.string.possible_duplicates_body))
                candidates.forEach { c ->
                    val p = c.summary.patient
                    val who = if (c.restricted) "${p.displayId} (${stringResource(R.string.not_assigned_to_you)})"
                    else "${p.fullName} · ${p.displayId} · ${p.dateOfBirth.format(DATE)}"
                    val reasons = c.reasons.map { reasonLabel(it) }.joinToString()
                    Text("• $who — $reasons", style = MediNestTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.register_anyway)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.review_details)) } },
    )
}

@Composable
private fun reasonLabel(r: DuplicateReason) = stringResource(
    when (r) {
        DuplicateReason.SAME_NAME_AND_DOB -> R.string.dup_same_name_dob
        DuplicateReason.SIMILAR_NAME_AND_DOB -> R.string.dup_similar_name_dob
        DuplicateReason.SAME_PHONE -> R.string.dup_same_phone
        DuplicateReason.SAME_NAME -> R.string.dup_same_name
    },
)

internal val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
