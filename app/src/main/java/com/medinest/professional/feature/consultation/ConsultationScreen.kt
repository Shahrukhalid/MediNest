package com.medinest.professional.feature.consultation

import androidx.compose.material.icons.filled.Edit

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
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Diagnosis
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.Encounter
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.feature.patients.LoadState
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
fun fieldLabel(key: String): String = stringResource(
    when (key) {
        "chiefComplaint" -> R.string.f_chief_complaint
        "symptoms" -> R.string.f_symptoms
        "symptomDuration" -> R.string.f_symptom_duration
        "relevantHistory" -> R.string.f_relevant_history
        "examinationFindings" -> R.string.f_examination
        "assessment" -> R.string.f_assessment
        "treatmentPlan" -> R.string.f_treatment_plan
        "followUpInstructions" -> R.string.f_follow_up_instructions
        "followUpDate" -> R.string.f_follow_up_date
        "diagnosis" -> R.string.diagnoses
        else -> R.string.field_notes
    },
)

@Composable
fun ConsultationScreen(openPrescription: (String) -> Unit, viewModel: ConsultationViewModel = hiltViewModel()) {
    val enc by viewModel.encounter.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding),
        verticalArrangement = Arrangement.spacedBy(sp.md),
    ) {
        when (val e = enc) {
            LoadState.Loading -> repeat(3) { SkeletonBlock() }
            is LoadState.Error -> ErrorState(e.message)
            is LoadState.Ready -> e.value?.let { Body(it, viewModel, openPrescription) } ?: ErrorState(stringResource(R.string.consultation_not_found))
        }
    }
}

@Composable
private fun Body(e: Encounter, vm: ConsultationViewModel, openPrescription: (String) -> Unit) {
    val ed by vm.editor.collectAsStateWithLifecycle()
    val patient by vm.patient.collectAsStateWithLifecycle()
    val diagnoses by vm.diagnoses.collectAsStateWithLifecycle()
    val amendments by vm.amendments.collectAsStateWithLifecycle()
    val editable = vm.editable(e)
    val finalized = e.status == EncounterStatus.FINALIZED
    var confirmFinalize by remember { mutableStateOf(false) }
    var addDx by remember { mutableStateOf(false) }
    var dxError by remember { mutableStateOf<Diagnosis?>(null) }
    var recordVitals by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val sp = MediNestTheme.spacing

    com.medinest.professional.core.designsystem.component.PageHero(
        patient?.fullName ?: "…", androidx.compose.material.icons.Icons.Filled.Edit,
        subtitle = "${DATE_TIME.format(e.at)} · ${e.doctorName ?: "—"}", tone = com.medinest.professional.core.designsystem.component.HeroTones.Ocean,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatusChip(
                stringResource(if (finalized) R.string.status_finalized else R.string.status_draft),
                if (finalized) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
            )
            if (e.version > 1) StatusChip(stringResource(R.string.amended_times, e.version - 1), ClinicalStatus.Info)
        }
    }
    ed.info?.let { StatusChip(it, ClinicalStatus.Healthy) }
    ed.error?.let { ErrorState(it.message) }

    if (editable) Editor(ed.content, vm, ed.error?.field) else ReadOnly(e.content)

    if (ed.amending) {
        FormField(stringResource(R.string.amendment_reason), ed.reason, vm::editReason, error = ed.error?.takeIf { it.field == "reason" }?.message, singleLine = false)
    }

    // Actions
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        when {
            !finalized && vm.isAuthor(e) -> {
                MediNestButton(stringResource(R.string.save_draft), vm::saveDraft, kind = ButtonKind.Secondary, enabled = !ed.saving)
                MediNestButton(stringResource(R.string.finalize), { confirmFinalize = true }, enabled = !ed.saving)
            }
            finalized && ed.amending -> {
                MediNestButton(stringResource(R.string.cancel), { vm.cancelAmending(e) }, kind = ButtonKind.Secondary)
                MediNestButton(stringResource(R.string.save_amendment), vm::saveAmendment, enabled = !ed.saving)
            }
            finalized && vm.canWrite -> MediNestButton(stringResource(R.string.amend), { vm.startAmending(e) }, kind = ButtonKind.Secondary)
        }
        if (finalized) MediNestButton(stringResource(R.string.print_summary), {
            val p = patient ?: return@MediNestButton
            val dx = (diagnoses as? LoadState.Ready)?.value.orEmpty()
            val am = (amendments as? LoadState.Ready)?.value.orEmpty()
            ConsultationPrinter.print(context, p, e, dx, am)
        }, kind = ButtonKind.Secondary)
        if (finalized) {
            var askLanguage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            MediNestButton(stringResource(R.string.visit_summary_print), { askLanguage = true }, kind = ButtonKind.Secondary)
            if (askLanguage) com.medinest.professional.core.designsystem.component.GlassAlertDialog(
                onDismissRequest = { askLanguage = false },
                title = { Text(stringResource(R.string.visit_summary_print)) },
                text = { Text(stringResource(R.string.visit_summary_explain)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        askLanguage = false
                        val p = patient ?: return@TextButton
                        VisitSummaryPrinter.print(context, p, e, (diagnoses as? LoadState.Ready)?.value.orEmpty(), SummaryLanguage.ENGLISH)
                    }) { Text(stringResource(R.string.language_english)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        askLanguage = false
                        val p = patient ?: return@TextButton
                        VisitSummaryPrinter.print(context, p, e, (diagnoses as? LoadState.Ready)?.value.orEmpty(), SummaryLanguage.URDU)
                    }) { Text(stringResource(R.string.language_urdu)) }
                },
            )
        }
    }

    // Diagnoses
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(stringResource(R.string.diagnoses), Modifier.weight(1f))
        val canAddDx = vm.canWrite && (finalized || vm.isAuthor(e))
        if (canAddDx) TextButton(onClick = { addDx = true }) { Text(stringResource(R.string.add)) }
    }
    when (val d = diagnoses) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(d.message)
        is LoadState.Ready -> if (d.value.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else d.value.forEach { dx ->
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            dx.description + (dx.code?.let { " ($it)" } ?: ""),
                            style = MediNestTheme.typography.titleSmall,
                            textDecoration = if (dx.enteredInError) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        )
                        Text(
                            certaintyLabel(dx.certainty) + if (dx.isPrimary) " · " + stringResource(R.string.primary) else "",
                            style = MediNestTheme.typography.bodySmall,
                        )
                    }
                    if (dx.enteredInError) StatusChip(stringResource(R.string.entered_in_error), ClinicalStatus.Critical)
                    else if (vm.canWrite && (finalized || vm.isAuthor(e))) TextButton(onClick = { dxError = dx }) { Text(stringResource(R.string.entered_in_error)) }
                }
            }
        }
    }

    // Vitals and prescription for this consultation
    val opened by vm.openedPrescription.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(opened) { opened?.let { openPrescription(it); vm.consumeOpenedPrescription() } }
    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        if (vm.canRecordVitals) MediNestButton(stringResource(R.string.record_vitals), { recordVitals = true }, kind = ButtonKind.Secondary)
        if (vm.canPrescribe) MediNestButton(stringResource(R.string.prescribe), { vm.prescribe(e.patientId) }, kind = ButtonKind.Secondary)
    }

    // Linked documents & lab reports for this consultation
    val linkedDocs by vm.linkedDocuments.collectAsStateWithLifecycle()
    val linkedLabs by vm.linkedLabs.collectAsStateWithLifecycle()
    val allDocs by vm.patientDocuments.collectAsStateWithLifecycle()
    var pickDoc by remember { mutableStateOf(false) }
    if (vm.canViewDocs || linkedLabs.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.consultation_linked_docs), Modifier.weight(1f))
            if ((vm.canUploadDocs || vm.canWrite) && allDocs.any { it.encounterId != e.id }) {
                TextButton(onClick = { pickDoc = true }) { Text(stringResource(R.string.link_document)) }
            }
        }
        if (linkedDocs.isEmpty() && linkedLabs.isEmpty()) {
            Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant, style = MediNestTheme.typography.bodySmall)
        } else {
            linkedDocs.forEach { d ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.title, style = MediNestTheme.typography.titleSmall)
                            Text(d.category.label, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        if (vm.canUploadDocs || vm.canWrite) TextButton(onClick = { vm.linkDocument(d.id, false) }) { Text(stringResource(R.string.unlink)) }
                    }
                }
            }
            linkedLabs.forEach { lr ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Text("${lr.category.label} · ${lr.reportDate} (${lr.status.name.lowercase()})", style = MediNestTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (pickDoc) GlassAlertDialog(
        onDismissRequest = { pickDoc = false },
        title = { Text(stringResource(R.string.link_document)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val unlinked = allDocs.filter { it.encounterId != e.id }
                if (unlinked.isEmpty()) Text(stringResource(R.string.none_recorded))
                else unlinked.forEach { d ->
                    TextButton(onClick = { vm.linkDocument(d.id, true); pickDoc = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("${d.title} (${d.category.label})")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickDoc = false }) { Text(stringResource(R.string.close)) } },
    )

    // Amendment history
    val am = (amendments as? LoadState.Ready)?.value.orEmpty()
    if (am.isNotEmpty()) {
        SectionHeading(stringResource(R.string.amendment_history))
        am.forEach { a ->
            NeuCard(Modifier.fillMaxWidth()) {
                Text("${fieldLabel(a.field)} · ${DATE_TIME.format(a.at)} · ${a.byName ?: "—"}", style = MediNestTheme.typography.labelMedium)
                Text(stringResource(R.string.amend_was, a.oldValue.ifBlank { "—" }), style = MediNestTheme.typography.bodySmall)
                Text(stringResource(R.string.amend_now, a.newValue.ifBlank { "—" }), style = MediNestTheme.typography.bodySmall)
                Text(stringResource(R.string.amend_reason, a.reason), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
    }

    if (confirmFinalize) GlassAlertDialog(
        onDismissRequest = { confirmFinalize = false },
        title = { Text(stringResource(R.string.finalize)) },
        text = { Text(stringResource(R.string.finalize_body)) },
        confirmButton = { TextButton(onClick = { vm.finalize(); confirmFinalize = false }) { Text(stringResource(R.string.finalize)) } },
        dismissButton = { TextButton(onClick = { confirmFinalize = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (addDx) AddDiagnosisDialog(finalized, onDismiss = { addDx = false }) { desc, code, cert, primary, reason ->
        vm.addDiagnosis(desc, code, cert, primary, reason); addDx = false
    }
    dxError?.let { dx ->
        var reason by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { dxError = null },
            title = { Text(stringResource(R.string.entered_in_error)) },
            text = {
                Column {
                    Text(stringResource(R.string.dx_error_body, dx.description))
                    if (finalized) FormField(stringResource(R.string.amendment_reason), reason, { reason = it })
                }
            },
            confirmButton = { TextButton(enabled = !finalized || reason.isNotBlank(), onClick = { vm.markDiagnosisInError(dx.id, reason); dxError = null }) { Text(stringResource(R.string.confirm)) } },
            dismissButton = { TextButton(onClick = { dxError = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (recordVitals) RecordVitalsDialog(onDismiss = { recordVitals = false }, onSubmit = { inputs, at -> vm.recordVitals(e.patientId, inputs, at) })
}

@Composable
private fun certaintyLabel(c: DiagnosisCertainty) = stringResource(
    when (c) {
        DiagnosisCertainty.CONFIRMED -> R.string.dx_confirmed
        DiagnosisCertainty.PROVISIONAL -> R.string.dx_provisional
        DiagnosisCertainty.DIFFERENTIAL -> R.string.dx_differential
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Editor(c: EncounterContent, vm: ConsultationViewModel, errorField: String?) {
    var pickDate by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
            FormField(fieldLabel("chiefComplaint"), c.chiefComplaint, { v -> vm.edit { copy(chiefComplaint = v) } },
                error = if (errorField == "chiefComplaint") stringResource(R.string.required_to_finalize) else null, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("symptoms"), c.symptoms, { v -> vm.edit { copy(symptoms = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("symptomDuration"), c.symptomDuration, { v -> vm.edit { copy(symptomDuration = v) } })
            FormField(fieldLabel("relevantHistory"), c.relevantHistory, { v -> vm.edit { copy(relevantHistory = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("examinationFindings"), c.examinationFindings, { v -> vm.edit { copy(examinationFindings = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("assessment"), c.assessment, { v -> vm.edit { copy(assessment = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("treatmentPlan"), c.treatmentPlan, { v -> vm.edit { copy(treatmentPlan = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            FormField(fieldLabel("followUpInstructions"), c.followUpInstructions, { v -> vm.edit { copy(followUpInstructions = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.weight(1f)) {
                    Text(c.followUpDate?.let { "${fieldLabel("followUpDate")}: ${it.format(DAY)}" } ?: stringResource(R.string.set_follow_up_date))
                }
                if (c.followUpDate != null) TextButton(onClick = { vm.edit { copy(followUpDate = null) } }) { Text(stringResource(R.string.clear)) }
            }
            FormField(fieldLabel("notes"), c.notes, { v -> vm.edit { copy(notes = v) } }, singleLine = false, capitalization = KeyboardCapitalization.Sentences)
        }
    }
    if (pickDate) {
        val today = LocalDate.now()
        val st = rememberDatePickerState(
            initialSelectedDateMillis = c.followUpDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { ms -> vm.edit { copy(followUpDate = java.time.Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()) } }
                    pickDate = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(st) }
    }
}

@Composable
private fun ReadOnly(c: EncounterContent) {
    NeuCard(Modifier.fillMaxWidth()) {
        c.fields().forEach { (k, v) ->
            if (v.isNotBlank()) {
                Text(fieldLabel(k), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                Text(if (k == "followUpDate") runCatching { LocalDate.parse(v).format(DAY) }.getOrDefault(v) else v, style = MediNestTheme.clinicalType.document, modifier = Modifier.padding(bottom = MediNestTheme.spacing.sm))
            }
        }
    }
}

@Composable
private fun AddDiagnosisDialog(
    finalized: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, DiagnosisCertainty, Boolean, String?) -> Unit,
) {
    var desc by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var cert by remember { mutableStateOf(DiagnosisCertainty.PROVISIONAL) }
    var primary by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_diagnosis)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                FormField(stringResource(R.string.dx_description), desc, { desc = it }, capitalization = KeyboardCapitalization.Sentences)
                FormField(stringResource(R.string.dx_code), code, { code = it.uppercase() })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                    DiagnosisCertainty.entries.forEach { c -> FilterChip(c == cert, { cert = c }, { Text(certaintyLabel(c)) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(primary, { primary = it })
                    Text(stringResource(R.string.primary))
                }
                if (finalized) FormField(stringResource(R.string.amendment_reason), reason, { reason = it })
                Text(stringResource(R.string.dx_clinician_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = desc.isNotBlank() && (!finalized || reason.isNotBlank()), onClick = { onSave(desc, code, cert, primary, reason.takeIf { finalized }) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
