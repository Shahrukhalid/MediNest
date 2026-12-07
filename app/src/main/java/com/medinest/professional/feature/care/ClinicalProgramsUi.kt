package com.medinest.professional.feature.care

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FilterChip
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.CaregiverLinkInput
import com.medinest.professional.core.model.ChronicConditionType
import com.medinest.professional.core.model.ChronicEvaluator
import com.medinest.professional.core.model.ChronicMetricInput
import com.medinest.professional.core.model.ChronicMetricName
import com.medinest.professional.core.model.ChronicTargetInput
import com.medinest.professional.core.model.ClinicVisit
import com.medinest.professional.core.model.ClinicVisitStage
import com.medinest.professional.core.model.EntryProvenance
import com.medinest.professional.core.model.FamilyRelationRole
import com.medinest.professional.core.model.PreventiveInput
import com.medinest.professional.core.model.PreventiveKind
import com.medinest.professional.core.model.PreventiveStatus
import com.medinest.professional.core.model.ReferralInput
import com.medinest.professional.core.model.ReferralPriority
import com.medinest.professional.core.model.ReferralStatus
import com.medinest.professional.core.model.RehabExerciseInput
import com.medinest.professional.core.model.RehabPlan
import com.medinest.professional.core.model.RehabPlanInput
import com.medinest.professional.core.model.RehabSessionInput
import com.medinest.professional.core.model.RiskLevel
import com.medinest.professional.core.model.TriageAcuity
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun FormError?.forField(name: String): String? = this?.takeIf { it.field == name }?.message

// -------------------- 1. Chronic Disease Management --------------------

@Composable
fun ChronicCareSection(ageYears: Int, vm: ClinicalProgramsViewModel = hiltViewModel()) {
    val targetsState by vm.targets.collectAsStateWithLifecycle()
    val metricsState by vm.metrics.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var addTarget by remember { mutableStateOf(false) }
    var logMetric by remember { mutableStateOf(false) }
    var selectedCondition by remember { mutableStateOf<ChronicConditionType?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.chronic_care_title), Modifier.weight(1f))
            if (vm.canRecordVitals || vm.canWriteClinical) {
                TextButton(onClick = { addTarget = true }) { Text(stringResource(R.string.chronic_add_target)) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selectedCondition == null, { selectedCondition = null }, { Text(stringResource(R.string.all_items)) })
            ChronicConditionType.entries.forEach { c ->
                FilterChip(selectedCondition == c, { selectedCondition = c }, { Text(c.label) })
            }
        }
        if (vm.canRecordVitals || vm.canWriteClinical) {
            MediNestButton(stringResource(R.string.chronic_log_metric), { logMetric = true }, Modifier.fillMaxWidth())
        }

        val targets = (targetsState as? LoadState.Ready)?.value.orEmpty()
            .filter { selectedCondition == null || it.conditionType == selectedCondition }
        if (targets.isNotEmpty()) {
            SectionHeading(stringResource(R.string.chronic_targets_heading))
            targets.forEach { t ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${t.targetLabel} (${t.conditionType.label})", style = MediNestTheme.typography.titleSmall)
                            Text("Target: ${t.targetMin ?: ""}–${t.targetMax ?: ""} ${t.unit}", style = MediNestTheme.typography.bodySmall)
                            t.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                        }
                        StatusChip(
                            stringResource(if (t.isApproved) R.string.clinician_approved else R.string.pending_clinician_approval),
                            if (t.isApproved) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
                        )
                    }
                    if (!t.isApproved && vm.canWriteClinical) {
                        TextButton(onClick = { vm.approveTarget(t.id) }) { Text(stringResource(R.string.approve_care_plan)) }
                    }
                }
            }
        }

        val metrics = (metricsState as? LoadState.Ready)?.value.orEmpty()
            .filter { selectedCondition == null || it.conditionType == selectedCondition }
        when (metricsState) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState((metricsState as LoadState.Error).message)
            is LoadState.Ready -> {
                val latestBp = metrics.firstOrNull { it.metricName == ChronicMetricName.HOME_BP || it.metricName == ChronicMetricName.CV_SYSTOLIC_BASELINE }?.valueNum
                val hasDiabetes = metrics.any { it.conditionType == ChronicConditionType.DIABETES }
                Text(
                    ChronicEvaluator.cvRiskTier(ageYears, latestBp, hasDiabetes, smoker = false),
                    style = MediNestTheme.typography.labelSmall,
                    color = MediNestTheme.scheme.onSurfaceVariant,
                )
                if (metrics.isEmpty()) {
                    EmptyState(stringResource(R.string.chronic_empty), "")
                } else {
                    metrics.forEach { m ->
                        val linkedTarget = targets.firstOrNull { it.id == m.targetId }
                            ?: targets.firstOrNull { it.conditionType == m.conditionType && it.isApproved }
                        val cue = ChronicEvaluator.targetCue(m.valueNum, linkedTarget)
                        val displayVal = if (m.value2Num != null) "${m.valueNum.toInt()}/${m.value2Num.toInt()} ${m.unit}" else "${m.valueNum} ${m.unit}"
                        NeuCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${m.metricName.label}: $displayVal", style = MediNestTheme.typography.titleSmall)
                                    Text("${m.provenance.label} · ${DATE_TIME.format(m.recordedAt)}", style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                                    m.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                                }
                                cue?.let { StatusChip(it, if (it.startsWith("Within")) ClinicalStatus.Healthy else ClinicalStatus.FollowUp) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (addTarget) AddChronicTargetDialog(onDismiss = { addTarget = false }, onSave = { inp -> vm.addTarget(inp).also { if (it == null) addTarget = false } })
    if (logMetric) LogChronicMetricDialog(targets = (targetsState as? LoadState.Ready)?.value.orEmpty(), onDismiss = { logMetric = false }, onSave = { inp -> vm.logMetric(inp).also { if (it == null) logMetric = false } })
}

@Composable
private fun AddChronicTargetDialog(onDismiss: () -> Unit, onSave: suspend (ChronicTargetInput) -> FormError?) {
    var cond by remember { mutableStateOf(ChronicConditionType.DIABETES) }
    var label by remember { mutableStateOf("Fasting glucose") }
    var min by remember { mutableStateOf("80") }
    var max by remember { mutableStateOf("130") }
    var unit by remember { mutableStateOf("mg/dL") }
    var notes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chronic_add_target)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ChronicConditionType.entries.forEach { c ->
                        FilterChip(cond == c, {
                            cond = c
                            when (c) {
                                ChronicConditionType.DIABETES -> { label = "Fasting glucose"; min = "80"; max = "130"; unit = "mg/dL" }
                                ChronicConditionType.HYPERTENSION -> { label = "Home systolic BP"; min = "90"; max = "130"; unit = "mmHg" }
                                ChronicConditionType.ASTHMA -> { label = "Peak expiratory flow"; min = "350"; max = "600"; unit = "L/min" }
                                ChronicConditionType.CV_RISK -> { label = "LDL cholesterol target"; min = "0"; max = "100"; unit = "mg/dL" }
                            }
                        }, { Text(c.label) })
                    }
                }
                FormField("Target name", label, { label = it }, error = err.forField("targetLabel"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Min", min, { min = it }, Modifier.weight(1f), error = err.forField("targetMin"))
                    FormField("Max", max, { max = it }, Modifier.weight(1f), error = err.forField("targetMax"))
                }
                FormField("Unit", unit, { unit = it }, error = err.forField("unit"))
                FormField("Notes (optional)", notes, { notes = it })
                err?.takeIf { it.field == null }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { err = onSave(ChronicTargetInput(cond, label, min, max, unit, notes)) } }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun LogChronicMetricDialog(
    targets: List<com.medinest.professional.core.model.ChronicCareTarget>,
    onDismiss: () -> Unit,
    onSave: suspend (ChronicMetricInput) -> FormError?,
) {
    var metric by remember { mutableStateOf(ChronicMetricName.FASTING_GLUCOSE) }
    var val1 by remember { mutableStateOf("") }
    var val2 by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(EntryProvenance.CLINICIAN) }
    var notes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chronic_log_metric)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ChronicMetricName.entries.forEach { m -> FilterChip(metric == m, { metric = m }, { Text(m.label) }) }
                }
                FormField("${metric.label} (${metric.defaultUnit})", val1, { val1 = it }, error = err.forField("valueNum"))
                if (metric == ChronicMetricName.HOME_BP) {
                    FormField("Diastolic BP (mmHg)", val2, { val2 = it }, error = err.forField("value2Num"))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(EntryProvenance.CLINICIAN, EntryProvenance.PATIENT, EntryProvenance.CAREGIVER).forEach { s ->
                        FilterChip(source == s, { source = s }, { Text(s.label) })
                    }
                }
                FormField("Notes (optional)", notes, { notes = it })
                err?.takeIf { it.field == null }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            val matchTarget = targets.firstOrNull { it.conditionType == metric.condition && it.active }?.id
            TextButton(onClick = { scope.launch { err = onSave(ChronicMetricInput(metric, val1, val2, metric.defaultUnit, matchTarget, source, notes)) } }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// -------------------- 2. Preventive Healthcare --------------------

@Composable
fun PreventiveCareSection(vm: ClinicalProgramsViewModel = hiltViewModel()) {
    val state by vm.preventive.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var addDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.preventive_care_title), Modifier.weight(1f))
            if (vm.canRecordVitals || vm.canWriteClinical) TextButton(onClick = { addDialog = true }) { Text(stringResource(R.string.add)) }
        }
        when (val st = state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.preventive_empty), "")
            } else st.value.forEach { item ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MediNestTheme.typography.titleSmall)
                            Text("${item.kind.label} · ${item.detail}", style = MediNestTheme.typography.bodySmall)
                            item.familyRelation?.let { Text("Relation: $it", style = MediNestTheme.typography.labelSmall) }
                            item.dueOn?.let { Text("Due: $it", style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                        }
                        StatusChip(
                            item.status.label,
                            when (item.status) {
                                PreventiveStatus.COMPLETED -> ClinicalStatus.Healthy
                                PreventiveStatus.OVERDUE -> ClinicalStatus.Critical
                                PreventiveStatus.DUE -> ClinicalStatus.FollowUp
                                else -> ClinicalStatus.Info
                            },
                        )
                    }
                    if (item.status == PreventiveStatus.DUE && (vm.canRecordVitals || vm.canWriteClinical)) {
                        TextButton(onClick = { vm.completePreventive(item.id) }) { Text(stringResource(R.string.mark_completed)) }
                    }
                }
            }
        }
    }

    if (addDialog) {
        var kind by remember { mutableStateOf(PreventiveKind.SCREENING) }
        var title by remember { mutableStateOf("") }
        var detail by remember { mutableStateOf("") }
        var due by remember { mutableStateOf(LocalDate.now().plusDays(30).toString()) }
        var relation by remember { mutableStateOf("") }
        var risk by remember { mutableStateOf<RiskLevel?>(null) }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text(stringResource(R.string.preventive_care_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PreventiveKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k.label) }) }
                    }
                    FormField("Title", title, { title = it }, error = err.forField("title"))
                    FormField("Details", detail, { detail = it }, error = err.forField("detail"))
                    if (kind == PreventiveKind.FAMILY_HISTORY) {
                        FormField("Family relation (e.g. Mother, Sibling)", relation, { relation = it })
                    } else {
                        FormField("Due date (YYYY-MM-DD)", due, { due = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RiskLevel.entries.forEach { r -> FilterChip(risk == r, { risk = if (risk == r) null else r }, { Text("Risk: ${r.label}") }) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val d = runCatching { LocalDate.parse(due.trim()) }.getOrNull()
                    scope.launch {
                        err = vm.addPreventive(
                            PreventiveInput(
                                kind = kind, title = title, detail = detail, dueOn = if (kind == PreventiveKind.FAMILY_HISTORY) null else d,
                                status = if (kind == PreventiveKind.FAMILY_HISTORY) PreventiveStatus.INFO else PreventiveStatus.DUE,
                                riskLevel = risk, familyRelation = relation,
                            ),
                        )
                        if (err == null) addDialog = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// -------------------- 3. Family & Caregivers --------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FamilyCaregiversSection(vm: ClinicalProgramsViewModel = hiltViewModel()) {
    val state by vm.caregivers.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var addDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.family_caregivers_title), Modifier.weight(1f))
            if (vm.canEditDemo || vm.canWriteClinical) TextButton(onClick = { addDialog = true }) { Text(stringResource(R.string.add)) }
        }
        when (val st = state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                Text(stringResource(R.string.caregivers_empty), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            } else st.value.forEach { c ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.caregiverName, style = MediNestTheme.typography.titleSmall)
                            Text("${c.relationship.label}${c.phone?.let { " · $it" } ?: ""}", style = MediNestTheme.typography.bodySmall)
                        }
                        StatusChip(
                            stringResource(if (c.active && c.consentGranted) R.string.consent_granted_label else R.string.consent_revoked_label),
                            if (c.active && c.consentGranted) ClinicalStatus.Healthy else ClinicalStatus.Info,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (c.canLogCare) StatusChip("Care logs", ClinicalStatus.Info)
                        if (c.canReceiveReminders) StatusChip("Delegated reminders", ClinicalStatus.Info)
                        if (c.canViewClinicalSummary) StatusChip("Summary access", ClinicalStatus.Info)
                    }
                    if (c.active && (vm.canEditDemo || vm.canWriteClinical)) {
                        TextButton(onClick = { vm.revokeCaregiver(c.id) }) { Text(stringResource(R.string.revoke_consent)) }
                    }
                }
            }
        }
    }

    if (addDialog) {
        var name by remember { mutableStateOf("") }
        var rel by remember { mutableStateOf(FamilyRelationRole.PARENT) }
        var phone by remember { mutableStateOf("") }
        var canLog by remember { mutableStateOf(true) }
        var canRem by remember { mutableStateOf(true) }
        var canSum by remember { mutableStateOf(false) }
        var consent by remember { mutableStateOf(false) }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text(stringResource(R.string.add_caregiver)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Caregiver full name", name, { name = it }, error = err.forField("caregiverName"))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FamilyRelationRole.entries.forEach { r -> FilterChip(rel == r, { rel = r }, { Text(r.label) }) }
                    }
                    FormField("Phone (optional)", phone, { phone = it })
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(canLog, { canLog = it }); Text("Authorized to log daily care") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(canRem, { canRem = it }); Text("Receive delegated reminders") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(canSum, { canSum = it }); Text("View clinical summary") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(consent, { consent = it }); Text("Explicit patient/guardian consent recorded") }
                    err?.takeIf { it.field == null }?.let { ErrorState(it.message) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        err = vm.addCaregiver(CaregiverLinkInput(null, name, rel, phone, consent, canLog, canRem, canSum))
                        if (err == null) addDialog = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// -------------------- 4. Specialist Referrals --------------------

@Composable
fun ReferralsSection(vm: ClinicalProgramsViewModel = hiltViewModel()) {
    val state by vm.referrals.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    val ctx = LocalContext.current
    var createDialog by remember { mutableStateOf(false) }
    var outcomeTarget by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.referrals_title), Modifier.weight(1f))
            if (vm.canWriteClinical) TextButton(onClick = { createDialog = true }) { Text(stringResource(R.string.add)) }
        }
        when (val st = state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.referrals_empty), "")
            } else st.value.forEach { ref ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${ref.specialty} · ${ref.referredToName}", style = MediNestTheme.typography.titleSmall)
                            ref.referredToFacility?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                            Text(ref.reason, style = MediNestTheme.typography.bodySmall)
                            ref.outcomeNotes?.let { Text("Outcome: $it", style = MediNestTheme.typography.labelSmall) }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusChip(ref.priority.label, if (ref.priority == ReferralPriority.EMERGENCY) ClinicalStatus.Critical else if (ref.priority == ReferralPriority.URGENT) ClinicalStatus.FollowUp else ClinicalStatus.Info)
                            StatusChip(ref.status.label, if (ref.status == ReferralStatus.COMPLETED) ClinicalStatus.Healthy else ClinicalStatus.Info)
                        }
                    }
                    Row {
                        TextButton(onClick = {
                            val letter = "SPECIALIST REFERRAL\nSpecialty: ${ref.specialty}\nTo: ${ref.referredToName} (${ref.referredToFacility.orEmpty()})\nPriority: ${ref.priority.label}\nReason: ${ref.reason}\nSummary: ${ref.clinicalSummary.orEmpty()}"
                            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, letter)
                            ctx.startActivity(Intent.createChooser(intent, "Share referral letter"))
                        }) { Text("Share summary") }
                        if (vm.canWriteClinical && ref.status != ReferralStatus.COMPLETED && ref.status != ReferralStatus.CANCELLED) {
                            TextButton(onClick = { outcomeTarget = ref.id }) { Text("Update outcome") }
                        }
                    }
                }
            }
        }
    }

    if (createDialog) {
        var specialty by remember { mutableStateOf("") }
        var toName by remember { mutableStateOf("") }
        var facility by remember { mutableStateOf("") }
        var priority by remember { mutableStateOf(ReferralPriority.ROUTINE) }
        var reason by remember { mutableStateOf("") }
        var summary by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text(stringResource(R.string.referrals_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Specialty", specialty, { specialty = it }, error = err.forField("specialty"))
                    FormField("Referred specialist", toName, { toName = it }, error = err.forField("referredToName"))
                    FormField("Facility (optional)", facility, { facility = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ReferralPriority.entries.forEach { p -> FilterChip(priority == p, { priority = p }, { Text(p.label) }) }
                    }
                    FormField("Clinical reason", reason, { reason = it }, error = err.forField("reason"))
                    FormField("Clinical summary (optional)", summary, { summary = it })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        err = vm.createReferral(ReferralInput(null, null, specialty, toName, facility, priority, reason, summary))
                        if (err == null) createDialog = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    outcomeTarget?.let { id ->
        var status by remember { mutableStateOf(ReferralStatus.COMPLETED) }
        var outcome by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { outcomeTarget = null },
            title = { Text("Update referral outcome") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ReferralStatus.SCHEDULED, ReferralStatus.COMPLETED, ReferralStatus.CANCELLED).forEach { st ->
                            FilterChip(status == st, { status = st }, { Text(st.label) })
                        }
                    }
                    FormField("Outcome notes", outcome, { outcome = it })
                }
            },
            confirmButton = { TextButton(onClick = { vm.updateReferral(id, status, outcome); outcomeTarget = null }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { outcomeTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// -------------------- 5. Rehabilitation & Physiotherapy --------------------

@Composable
fun RehabilitationSection(vm: ClinicalProgramsViewModel = hiltViewModel()) {
    val plansState by vm.rehabPlans.collectAsStateWithLifecycle()
    val sessionsState by vm.rehabSessions.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var addPlan by remember { mutableStateOf(false) }
    var logSessionFor by remember { mutableStateOf<RehabPlan?>(null) }
    var addExerciseFor by remember { mutableStateOf<RehabPlan?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.rehab_title), Modifier.weight(1f))
            if (vm.canWriteClinical || vm.canRecordVitals) TextButton(onClick = { addPlan = true }) { Text(stringResource(R.string.add)) }
        }
        val plans = (plansState as? LoadState.Ready)?.value.orEmpty()
        if (plans.isEmpty()) EmptyState(stringResource(R.string.rehab_empty), "")
        else plans.forEach { pl ->
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(pl.title, style = MediNestTheme.typography.titleSmall)
                        Text("${pl.injuryOrCondition} · ${pl.frequency}", style = MediNestTheme.typography.bodySmall)
                        Text("Goals: ${pl.goals}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                    StatusChip(pl.status.label, if (pl.approvedByDoctorId != null) ClinicalStatus.Healthy else ClinicalStatus.FollowUp)
                }
                pl.exercises.forEach { ex ->
                    Text("• ${ex.name} (${ex.sets}x${ex.reps}${ex.durationMin?.let { ", $it min" } ?: ""})", style = MediNestTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (pl.approvedByDoctorId == null && vm.canWriteClinical) {
                        TextButton(onClick = { vm.approveRehabPlan(pl.id) }) { Text(stringResource(R.string.approve_care_plan)) }
                    }
                    if (vm.canWriteClinical) {
                        TextButton(onClick = { addExerciseFor = pl }) { Text("Add exercise") }
                    }
                    if (pl.approvedByDoctorId != null && (vm.canRecordVitals || vm.canWriteClinical)) {
                        TextButton(onClick = { logSessionFor = pl }) { Text("Log session") }
                    }
                }
            }
        }

        val sessions = (sessionsState as? LoadState.Ready)?.value.orEmpty()
        if (sessions.isNotEmpty()) {
            SectionHeading("Recovery sessions & mobility scores")
            sessions.forEach { ses ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Text("Mobility ${ses.mobilityScore}/10 · Pain ${ses.painScore}/10 · ${ses.completedExercises} exercises", style = MediNestTheme.typography.titleSmall)
                    ses.milestoneNote?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                    Text(DATE_TIME.format(ses.sessionAt), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
        }
    }

    if (addPlan) {
        var title by remember { mutableStateOf("") }
        var inj by remember { mutableStateOf("") }
        var goals by remember { mutableStateOf("") }
        var freq by remember { mutableStateOf("3x weekly") }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { addPlan = false },
            title = { Text("New physiotherapy plan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Plan title", title, { title = it }, error = err.forField("title"))
                    FormField("Condition / injury", inj, { inj = it }, error = err.forField("injuryOrCondition"))
                    FormField("Recovery goals", goals, { goals = it }, error = err.forField("goals"))
                    FormField("Frequency", freq, { freq = it }, error = err.forField("frequency"))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { err = vm.createRehabPlan(RehabPlanInput(title, inj, goals, freq)); if (err == null) addPlan = false }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { addPlan = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    addExerciseFor?.let { pl ->
        var name by remember { mutableStateOf("") }
        var sets by remember { mutableStateOf("3") }
        var reps by remember { mutableStateOf("10") }
        var dur by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { addExerciseFor = null },
            title = { Text("Add exercise to ${pl.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Exercise name", name, { name = it }, error = err.forField("name"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormField("Sets", sets, { sets = it }, Modifier.weight(1f), error = err.forField("sets"))
                        FormField("Reps", reps, { reps = it }, Modifier.weight(1f), error = err.forField("reps"))
                    }
                    FormField("Duration (min, optional)", dur, { dur = it }, error = err.forField("durationMin"))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { err = vm.addRehabExercise(pl.id, RehabExerciseInput(name, sets, reps, dur), pl.exercises.size); if (err == null) addExerciseFor = null }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { addExerciseFor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    logSessionFor?.let { pl ->
        var mobility by remember { mutableIntStateOf(6) }
        var pain by remember { mutableIntStateOf(3) }
        var doneEx by remember { mutableStateOf(pl.exercises.size.toString()) }
        var note by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { logSessionFor = null },
            title = { Text("Log rehab session") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mobility score ($mobility/10)")
                    Slider(mobility.toFloat(), { mobility = it.toInt() }, valueRange = 0f..10f, steps = 9)
                    Text("Pain score ($pain/10)")
                    Slider(pain.toFloat(), { pain = it.toInt() }, valueRange = 0f..10f, steps = 9)
                    FormField("Completed exercises", doneEx, { doneEx = it })
                    FormField("Milestone note (optional)", note, { note = it })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { vm.logRehabSession(RehabSessionInput(pl.id, mobility, pain, note, doneEx)); logSessionFor = null }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { logSessionFor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

// -------------------- 6. Clinic Queue / Triage / Pending Labs / Discharge --------------------

@Composable
fun ClinicQueueScreen(
    openPatient: (String) -> Unit,
    openLab: (String) -> Unit,
    vm: ClinicWorkflowViewModel = hiltViewModel(),
) {
    val queueState by vm.activeQueue.collectAsStateWithLifecycle()
    val pendingLabs by vm.pendingLabs.collectAsStateWithLifecycle()
    val patients by vm.patients.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var checkInDialog by remember { mutableStateOf(false) }
    var dischargeTarget by remember { mutableStateOf<ClinicVisit?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.clinic_queue_title), style = MediNestTheme.clinicalType.pageTitle, modifier = Modifier.weight(1f))
            if (vm.canCheckIn) MediNestButton(stringResource(R.string.check_in_action), { checkInDialog = true }, kind = ButtonKind.Secondary)
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.clinic_queue_subtitle), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }

        SectionHeading(stringResource(R.string.waiting_queue_heading))
        when (val q = queueState) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(q.message)
            is LoadState.Ready -> if (q.value.isEmpty()) {
                EmptyState(stringResource(R.string.queue_empty), "")
            } else q.value.forEach { v ->
                NeuCard(Modifier.fillMaxWidth(), onClick = { openPatient(v.patientId) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${v.patientName} (${v.patientNumber})", style = MediNestTheme.typography.titleSmall)
                            v.chiefComplaint?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                            v.triageNotes?.let { Text("Triage: $it", style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                            Text("Checked in ${DATE_TIME.format(v.checkedInAt)}", style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusChip(v.triageAcuity.label, if (v.triageAcuity.level <= 2) ClinicalStatus.Critical else if (v.triageAcuity.level == 3) ClinicalStatus.FollowUp else ClinicalStatus.Info)
                            StatusChip(v.stage.label, ClinicalStatus.Healthy)
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (vm.canTriage && v.stage == ClinicVisitStage.CHECKED_IN) {
                            TextButton(onClick = { vm.advanceStage(v.id, ClinicVisitStage.TRIAGED) }) { Text("Mark triaged") }
                        }
                        if (vm.canTriage && v.stage.ordinal < ClinicVisitStage.IN_CONSULTATION.ordinal) {
                            TextButton(onClick = { vm.advanceStage(v.id, ClinicVisitStage.IN_CONSULTATION) }) { Text("Start consult") }
                        }
                        if (vm.canTriage && v.stage == ClinicVisitStage.IN_CONSULTATION) {
                            TextButton(onClick = { vm.advanceStage(v.id, ClinicVisitStage.LAB_REVIEW_PENDING) }) { Text("Lab pending") }
                        }
                        if (vm.canDischarge) {
                            TextButton(onClick = { dischargeTarget = v }) { Text("Discharge") }
                        }
                    }
                }
            }
        }

        if (pendingLabs.isNotEmpty()) {
            SectionHeading(stringResource(R.string.pending_lab_reviews_heading))
            pendingLabs.forEach { lab ->
                NeuCard(Modifier.fillMaxWidth(), onClick = { openLab(lab.reportId) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(lab.title, style = MediNestTheme.typography.titleSmall)
                            Text("${lab.patientName} · ${lab.reportDate}", style = MediNestTheme.typography.bodySmall)
                        }
                        StatusChip(lab.status.name, ClinicalStatus.FollowUp)
                    }
                }
            }
        }
    }

    if (checkInDialog) {
        var selectedPid by remember { mutableStateOf(patients.firstOrNull()?.patient?.id ?: "") }
        var acuity by remember { mutableStateOf(TriageAcuity.LESS_URGENT) }
        var complaint by remember { mutableStateOf("") }
        var triageNotes by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { checkInDialog = false },
            title = { Text(stringResource(R.string.check_in_action)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        patients.take(15).forEach { p ->
                            FilterChip(selectedPid == p.patient.id, { selectedPid = p.patient.id }, { Text(p.patient.fullName) })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TriageAcuity.entries.forEach { a -> FilterChip(acuity == a, { acuity = a }, { Text(a.label) }) }
                    }
                    FormField("Chief complaint", complaint, { complaint = it })
                    FormField("Triage vitals / notes", triageNotes, { triageNotes = it })
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selectedPid.isNotBlank(),
                    onClick = { scope.launch { vm.checkIn(selectedPid, acuity, complaint, triageNotes); checkInDialog = false } },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { checkInDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    dischargeTarget?.let { v ->
        var summary by remember { mutableStateOf("") }
        var followUp by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { dischargeTarget = null },
            title = { Text("Discharge: ${v.patientName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Discharge summary", summary, { summary = it }, error = err.forField("summary"))
                    FormField("Follow-up instructions", followUp, { followUp = it })
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch { err = vm.discharge(v.id, summary, followUp); if (err == null) dischargeTarget = null } }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { dischargeTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
