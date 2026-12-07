package com.medinest.professional.feature.prescription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.Checkbox
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.MedicationSafety
import com.medinest.professional.core.model.MedicationSource
import com.medinest.professional.core.model.MedicationStatus
import com.medinest.professional.core.model.PatientMedication
import com.medinest.professional.core.model.Prescription
import com.medinest.professional.core.model.PrescriptionItem
import com.medinest.professional.core.model.PrescriptionStatus
import com.medinest.professional.core.model.WarningKind
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.launch

@Composable
private fun rxStatusChip(s: PrescriptionStatus) = when (s) {
    PrescriptionStatus.DRAFT -> StatusChip(stringResource(R.string.status_draft), ClinicalStatus.FollowUp)
    PrescriptionStatus.ISSUED -> StatusChip(stringResource(R.string.status_issued), ClinicalStatus.Healthy)
    PrescriptionStatus.CANCELLED -> StatusChip(stringResource(R.string.status_cancelled), ClinicalStatus.Critical)
}

/** Patient profile tab: current medication list, reconciliation and prescriptions. */
@Composable
fun MedicationsTab(openPrescription: (String) -> Unit, vm: PatientMedicationsViewModel = hiltViewModel()) {
    val meds by vm.medications.collectAsStateWithLifecycle()
    val rxs by vm.prescriptions.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var addExternal by remember { mutableStateOf(false) }
    var stopTarget by remember { mutableStateOf<PatientMedication?>(null) }
    var refillConfigTarget by remember { mutableStateOf<PatientMedication?>(null) }
    var reconcile by remember { mutableStateOf(false) }
    LaunchedEffect(opened) { opened?.let { openPrescription(it); vm.consumeOpened() } }
    val sp = MediNestTheme.spacing

    message?.let { ErrorState(it) }
    MedicationScheduleAndAdherenceSection(vm)
    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        if (vm.canPrescribe) MediNestButton(stringResource(R.string.new_prescription), { vm.newPrescription() }, icon = Icons.Filled.Add)
        if (vm.canRecordExternal) MediNestButton(stringResource(R.string.add_external_med), { addExternal = true }, kind = ButtonKind.Secondary)
    }

    (meds as? LoadState.Ready)?.value
        ?.mapNotNull { m -> m.startedOn?.let { com.medinest.professional.core.designsystem.component.TimelineSpan(m.medicineName, it, m.stoppedOn, m.status == com.medinest.professional.core.model.MedicationStatus.ACTIVE) } }
        ?.takeIf { it.isNotEmpty() }
        ?.let { spans ->
            com.medinest.professional.core.designsystem.component.GlassPanel(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.medication_timeline))
                com.medinest.professional.core.designsystem.component.MedicationTimeline(spans, java.time.LocalDate.now())
            }
        }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(stringResource(R.string.current_medications), Modifier.weight(1f))
        if (vm.canPrescribe) TextButton(onClick = { reconcile = true }) { Text(stringResource(R.string.reconcile)) }
    }
    when (val m = meds) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(m.message)
        is LoadState.Ready -> if (m.value.isEmpty()) Text(stringResource(R.string.no_medications_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else m.value.forEach { med ->
            MedicationRow(
                m = med,
                canStop = vm.canPrescribe && med.status == MedicationStatus.ACTIVE,
                canConfigureRefill = vm.canLogDose && med.status == MedicationStatus.ACTIVE,
                onStop = { stopTarget = med },
                onConfigureRefill = { refillConfigTarget = med },
            )
        }
    }

    if (vm.canViewPrescriptions) {
        SectionHeading(stringResource(R.string.prescriptions))
        when (val r = rxs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(r.message)
            is LoadState.Ready -> if (r.value.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
            else r.value.forEach { p -> PrescriptionRowCard(p) { openPrescription(p.id) } }
        }
    }

    val scope = rememberCoroutineScope()
    if (addExternal) {
        var source by remember { mutableStateOf(MedicationSource.PATIENT_REPORTED) }
        var notes by remember { mutableStateOf("") }
        MedicineEntryDialog(
            title = stringResource(R.string.add_external_med), full = false, search = null, onDismiss = { addExternal = false },
            extra = {
                Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                    FilterChip(source == MedicationSource.PATIENT_REPORTED, { source = MedicationSource.PATIENT_REPORTED }, { Text(stringResource(R.string.src_patient_reported)) })
                    FilterChip(source == MedicationSource.EXTERNAL, { source = MedicationSource.EXTERNAL }, { Text(stringResource(R.string.src_external)) })
                }
                FormField(stringResource(R.string.field_notes), notes, { notes = it })
            },
            onSubmit = { input -> vm.addExternal(input, source, notes) },
        )
    }
    stopTarget?.let { med ->
        var reason by remember { mutableStateOf("") }
        var completed by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<String?>(null) }
        GlassAlertDialog(
            onDismissRequest = { stopTarget = null },
            title = { Text(stringResource(R.string.stop_medication, med.medicineName)) },
            text = {
                Column {
                    FormField(stringResource(R.string.reason), reason, { reason = it })
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(completed, { completed = it }); Text(stringResource(R.string.course_completed)) }
                    err?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = {
                    scope.launch { val e = vm.stop(med.id, reason, completed); if (e == null) stopTarget = null else err = e.message }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { stopTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    refillConfigTarget?.let { med ->
        ConfigureRefillDialog(
            medication = med,
            onDismiss = { refillConfigTarget = null },
            onSubmit = { rem, thr, en -> vm.configureRefill(med.id, rem, thr, en) },
        )
    }
    if (reconcile) {
        val active = (meds as? LoadState.Ready)?.value.orEmpty().filter { it.status == MedicationStatus.ACTIVE }
        val stopReasons = remember { mutableStateMapOf<String, String>() }
        var err by remember { mutableStateOf<String?>(null) }
        GlassAlertDialog(
            onDismissRequest = { reconcile = false },
            title = { Text(stringResource(R.string.reconcile_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.reconcile_body), style = MediNestTheme.typography.bodySmall)
                    if (active.isEmpty()) Text(stringResource(R.string.no_active_medications))
                    active.forEach { med ->
                        val stopping = med.id in stopReasons
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${med.medicineName} ${med.strength.orEmpty()}", Modifier.weight(1f))
                            FilterChip(!stopping, { stopReasons.remove(med.id) }, { Text(stringResource(R.string.continue_med)) })
                            FilterChip(stopping, { stopReasons[med.id] = stopReasons[med.id].orEmpty() }, { Text(stringResource(R.string.stop)) })
                        }
                        if (stopping) FormField(stringResource(R.string.reason), stopReasons[med.id].orEmpty(), { stopReasons[med.id] = it })
                    }
                    err?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = stopReasons.values.all { it.isNotBlank() }, onClick = {
                    scope.launch { val e = vm.reconcile(stopReasons.toMap()); if (e == null) reconcile = false else err = e.message }
                }) { Text(stringResource(R.string.mark_reconciled)) }
            },
            dismissButton = { TextButton(onClick = { reconcile = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MedicationRow(
    m: PatientMedication,
    canStop: Boolean,
    canConfigureRefill: Boolean = false,
    onStop: () -> Unit,
    onConfigureRefill: () -> Unit = {},
) {
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${m.medicineName} ${m.strength.orEmpty()}", style = MediNestTheme.typography.titleSmall)
                Text(listOfNotNull(m.dosage, m.route, m.frequency).joinToString(" · "), style = MediNestTheme.typography.bodySmall)
                Text(
                    stringResource(
                        when (m.source) {
                            MedicationSource.PRESCRIBED_HERE -> R.string.src_prescribed_here
                            MedicationSource.EXTERNAL -> R.string.src_external
                            MedicationSource.PATIENT_REPORTED -> R.string.src_patient_reported
                        },
                    ) + (m.lastReviewedAt?.let { " · " + stringResource(R.string.reviewed_on, DATE_TIME.format(it)) } ?: ""),
                    style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant,
                )
                if (m.refillAlertEnabled && m.remainingDoses != null) {
                    Text(
                        "${stringResource(R.string.remaining_doses_label)}: ${m.remainingDoses}",
                        style = MediNestTheme.typography.labelSmall,
                        color = if (m.needsRefill) MediNestTheme.colors.warning else MediNestTheme.scheme.onSurfaceVariant,
                    )
                }
                m.stopReason?.let { Text(stringResource(R.string.stop_reason_label, it), style = MediNestTheme.typography.labelSmall) }
            }
            StatusChip(
                stringResource(when (m.status) { MedicationStatus.ACTIVE -> R.string.status_active; MedicationStatus.STOPPED -> R.string.stopped; MedicationStatus.COMPLETED -> R.string.completed }),
                if (m.status == MedicationStatus.ACTIVE) ClinicalStatus.Healthy else ClinicalStatus.Info,
            )
        }
        Row {
            if (canConfigureRefill) TextButton(onClick = onConfigureRefill) { Text(stringResource(R.string.configure_refill)) }
            if (canStop) TextButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        }
    }
}

@Composable
private fun PrescriptionRowCard(p: Prescription, onClick: () -> Unit) {
    NeuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rx_items, p.itemCount), style = MediNestTheme.typography.titleSmall)
                Text("${DATE_TIME.format(p.issuedAt ?: p.createdAt)} · ${p.prescriberName ?: "—"}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            rxStatusChip(p.status)
        }
    }
}

@Composable
fun PrescriptionScreen(vm: PrescriptionViewModel = hiltViewModel()) {
    val rx by vm.prescription.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val patient by vm.patient.collectAsStateWithLifecycle()
    val allergies by vm.allergies.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val info by vm.info.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var ack by remember { mutableStateOf<PrescriptionItem?>(null) }
    var confirmIssue by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        val p = (rx as? LoadState.Ready)?.value
        when {
            rx is LoadState.Loading -> SkeletonBlock()
            rx is LoadState.Error -> ErrorState((rx as LoadState.Error).message)
            p == null -> ErrorState(stringResource(R.string.prescription_not_found))
            else -> {
                val editable = p.status == PrescriptionStatus.DRAFT && p.prescriberId == vm.staffId
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.prescription), style = MediNestTheme.clinicalType.pageTitle)
                    Text("${patient?.fullName ?: "…"} · ${patient?.displayId ?: ""}", style = MediNestTheme.typography.titleSmall)
                    Text("${DATE_TIME.format(p.issuedAt ?: p.createdAt)} · ${p.prescriberName ?: "—"}", style = MediNestTheme.typography.bodySmall)
                    Row(Modifier.padding(top = sp.sm)) { rxStatusChip(p.status) }
                    p.cancelReason?.let { Text(stringResource(R.string.cancel_reason_label, it), style = MediNestTheme.typography.bodySmall) }
                }
                // Allergy banner: always explicit, never silent.
                when (val a = allergies) {
                    null -> ErrorState(stringResource(R.string.allergies_unavailable))
                    else -> if (a.isEmpty()) StatusChip(stringResource(R.string.no_known_allergies_recorded), ClinicalStatus.Info)
                    else StatusChip(stringResource(R.string.allergies_list, a.joinToString { it.substance }), ClinicalStatus.Critical)
                }
                info?.let { StatusChip(it, ClinicalStatus.Healthy) }
                message?.let { ErrorState(it.message) }

                SectionHeading(stringResource(R.string.medicines))
                when (val l = items) {
                    LoadState.Loading -> SkeletonBlock()
                    is LoadState.Error -> ErrorState(l.message)
                    is LoadState.Ready -> if (l.value.isEmpty()) EmptyState(stringResource(R.string.no_medicines_added), "")
                    else l.value.forEachIndexed { i, item -> ItemCard(i + 1, item, editable, onAck = { ack = item }, onRemove = { vm.removeItem(item.id) }) }
                }
                Text(MedicationSafety.DISCLAIMER, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)

                if (editable) {
                    MediNestButton(stringResource(R.string.add_medicine), { adding = true }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, icon = Icons.Filled.Add)
                    var notes by remember(p.id) { mutableStateOf(p.pharmacyNotes.orEmpty()) }
                    FormField(stringResource(R.string.pharmacy_notes), notes, { notes = it }, singleLine = false)
                    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        MediNestButton(stringResource(R.string.save_notes), { vm.saveNotes(notes) }, kind = ButtonKind.Secondary)
                        MediNestButton(stringResource(R.string.issue_prescription), { confirmIssue = true })
                    }
                } else p.pharmacyNotes?.let { SectionHeading(stringResource(R.string.pharmacy_notes)); Text(it) }

                Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    if (p.status == PrescriptionStatus.ISSUED) MediNestButton(stringResource(R.string.print_summary), {
                        scope.launch { vm.printData()?.let { PrescriptionPrinter.print(context, it) } }
                    }, kind = ButtonKind.Secondary)
                    if (vm.canPrescribe && p.status != PrescriptionStatus.CANCELLED && (p.status == PrescriptionStatus.ISSUED || editable)) {
                        MediNestButton(stringResource(if (editable) R.string.discard_draft else R.string.cancel_prescription), { cancelling = true }, kind = ButtonKind.Critical)
                    }
                }
            }
        }
    }

    if (adding) MedicineEntryDialog(stringResource(R.string.add_medicine), full = true, search = vm::search, onDismiss = { adding = false }, onSubmit = vm::addItem)
    ack?.let { item ->
        var reason by remember(item.id) { mutableStateOf(item.overrideReason.orEmpty()) }
        var err by remember { mutableStateOf<String?>(null) }
        GlassAlertDialog(
            onDismissRequest = { ack = null },
            title = { Text(stringResource(R.string.review_warnings)) },
            text = {
                Column {
                    item.warnings.forEach { Text("• ${it.detail}", color = MediNestTheme.colors.critical) }
                    FormField(stringResource(R.string.override_reason), reason, { reason = it }, singleLine = false)
                    err?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = {
                    scope.launch { val e = vm.acknowledge(item.id, reason); if (e == null) ack = null else err = e.message }
                }) { Text(stringResource(R.string.prescribe_anyway)) }
            },
            dismissButton = { TextButton(onClick = { ack = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmIssue) GlassAlertDialog(
        onDismissRequest = { confirmIssue = false },
        title = { Text(stringResource(R.string.issue_prescription)) },
        text = { Text(stringResource(R.string.issue_body)) },
        confirmButton = { TextButton(onClick = { vm.issue(); confirmIssue = false }) { Text(stringResource(R.string.issue)) } },
        dismissButton = { TextButton(onClick = { confirmIssue = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (cancelling) {
        var reason by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        GlassAlertDialog(
            onDismissRequest = { cancelling = false },
            title = { Text(stringResource(R.string.cancel_prescription)) },
            text = {
                Column {
                    Text(stringResource(R.string.cancel_rx_body))
                    FormField(stringResource(R.string.reason), reason, { reason = it })
                    err?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch { val e = vm.cancel(reason); if (e == null) cancelling = false else err = e.message } }) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = { TextButton(onClick = { cancelling = false }) { Text(stringResource(R.string.back)) } },
        )
    }
}

@Composable
private fun ItemCard(n: Int, item: PrescriptionItem, editable: Boolean, onAck: () -> Unit, onRemove: () -> Unit) {
    val m = item.input
    NeuCard(Modifier.fillMaxWidth()) {
        Text("$n. ${m.medicineName} ${m.strength}".trim() + " (${m.activeIngredient})", style = MediNestTheme.typography.titleSmall)
        Text("${m.dosage} · ${m.route} · ${m.frequency} · ${m.duration} · ${stringResource(R.string.qty)} ${m.quantity}", style = MediNestTheme.typography.bodySmall)
        if (m.instructions.isNotBlank()) Text(m.instructions, style = MediNestTheme.typography.bodySmall)
        item.warnings.forEach { w ->
            StatusChip(
                w.detail,
                if (w.kind == WarningKind.DUPLICATE_THERAPY || w.kind == WarningKind.ALLERGY_CROSS_REACTIVITY) ClinicalStatus.FollowUp else ClinicalStatus.Critical,
            )
        }
        item.overrideReason?.let { Text(stringResource(R.string.override_recorded, it), style = MediNestTheme.typography.labelSmall) }
        if (editable) Row {
            if (item.warnings.isNotEmpty()) TextButton(onClick = onAck) { Text(stringResource(R.string.review_warnings)) }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove)) }
        }
    }
}

@Composable
fun CatalogScreen(vm: CatalogViewModel = hiltViewModel()) {
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Text(stringResource(R.string.medicine_catalog), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.catalog_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        MediNestButton(stringResource(R.string.add_medicine), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        when (val c = catalog) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(c.message)
            is LoadState.Ready -> if (c.value.isEmpty()) EmptyState(stringResource(R.string.catalog_empty), "")
            else c.value.forEach { m ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${m.name} ${m.strength.orEmpty()}", style = MediNestTheme.typography.titleSmall)
                            Text(listOfNotNull(m.activeIngredient, m.form, m.defaultRoute).joinToString(" · "), style = MediNestTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { vm.deactivate(m.id) }) { Text(stringResource(R.string.remove)) }
                    }
                }
            }
        }
    }
    if (adding) {
        var form by remember { mutableStateOf("") }
        MedicineEntryDialog(
            stringResource(R.string.add_medicine), full = false, search = null, onDismiss = { adding = false },
            extra = { FormField(stringResource(R.string.f_form), form, { form = it }) },
            onSubmit = { i -> vm.add(i.medicineName, i.activeIngredient, i.strength, form, i.route) },
        )
    }
}
