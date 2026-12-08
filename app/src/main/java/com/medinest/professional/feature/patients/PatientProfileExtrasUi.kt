package com.medinest.professional.feature.patients

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.DateField
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FilterChip
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AdvanceDirective
import com.medinest.professional.core.model.AlcoholUse
import com.medinest.professional.core.model.DirectiveInput
import com.medinest.professional.core.model.EmergencyInfo
import com.medinest.professional.core.model.IdentifiersInput
import com.medinest.professional.core.model.PatientIdentifiers
import com.medinest.professional.core.model.PatientTag
import com.medinest.professional.core.model.SmokingStatus
import com.medinest.professional.core.model.SocialHistory
import com.medinest.professional.core.model.SocialHistoryInput
import com.medinest.professional.core.model.SurgicalInput
import com.medinest.professional.core.model.TagColor
import com.medinest.professional.core.model.TagInput
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun FormError?.forField(name: String): String? = this?.takeIf { it.field == name }?.message

@Composable
private fun Muted(text: String) = Text(text, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)

@Composable
private fun LabeledValue(label: String, value: String?) {
    Row {
        Text("$label: ", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Text(value ?: stringResource(R.string.none_recorded), style = MediNestTheme.typography.bodySmall)
    }
}

/**
 * Overview-tab block for DB v23 profile details: a critical-alert banner, tags and alert flags,
 * emergency information and identifiers, surgical history and social history.
 */
@Composable
fun PatientProfileExtrasSection(vm: PatientProfileExtrasViewModel = hiltViewModel()) {
    val emergency by vm.emergency.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        AlertBanner((emergency as? LoadState.Ready)?.value, (tags as? LoadState.Ready)?.value.orEmpty())
        error?.let { m ->
            ErrorState(m)
            TextButton(onClick = vm::dismissError) { Text(stringResource(R.string.dismiss)) }
        }
        TagsBlock(tags, vm)
        EmergencyBlock(emergency, vm)
        if (vm.canViewClinical) {
            SurgicalBlock(vm)
            SocialBlock(vm)
        }
    }
}

@Composable
private fun AlertBanner(info: EmergencyInfo?, tags: List<PatientTag>) {
    val alerts = tags.filter { it.isAlert }
    val critical = info?.criticalAlert
    val dnr = info?.advanceDirective == AdvanceDirective.DNR
    if (critical == null && alerts.isEmpty() && !dnr) return
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
            StatusChip(stringResource(R.string.profile_alerts_title), ClinicalStatus.Critical)
            if (dnr) Text(AdvanceDirective.DNR.label, style = MediNestTheme.typography.titleSmall, color = MediNestTheme.scheme.error)
            critical?.let { Text(it, style = MediNestTheme.typography.titleSmall, color = MediNestTheme.scheme.error) }
            alerts.forEach { Text("• ${it.label}", style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.error) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsBlock(state: LoadState<List<PatientTag>>, vm: PatientProfileExtrasViewModel) {
    var manage by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.profile_tags_title), Modifier.weight(1f))
            if (vm.canTag) TextButton(onClick = { manage = true }) { Text(stringResource(R.string.profile_manage)) }
        }
        when (state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(state.message)
            is LoadState.Ready -> if (state.value.isEmpty()) Muted(stringResource(R.string.profile_tags_empty)) else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.value.forEach { t -> StatusChip(t.label, tagStatus(t)) }
                }
            }
        }
    }
    if (manage) ManageTagsDialog((state as? LoadState.Ready)?.value.orEmpty(), vm) { manage = false }
}

private fun tagStatus(t: PatientTag) = when {
    t.isAlert || t.color == TagColor.RED -> ClinicalStatus.Critical
    t.color == TagColor.ORANGE -> ClinicalStatus.FollowUp
    t.color == TagColor.GREEN -> ClinicalStatus.Healthy
    else -> ClinicalStatus.Info
}

@Composable
private fun ManageTagsDialog(current: List<PatientTag>, vm: PatientProfileExtrasViewModel, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(TagColor.BLUE) }
    var alert by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_tags_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                current.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(t.label, tagStatus(t), Modifier.weight(1f))
                        if (!t.isAlert || vm.canFlag) TextButton(onClick = { vm.removeTag(t.id) }) { Text(stringResource(R.string.remove)) }
                    }
                }
                FormField(stringResource(R.string.profile_tag_label), label, { label = it; err = null }, error = err.forField("label"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TagColor.entries.forEach { c -> FilterChip(color == c, { color = c }, { Text(c.label) }) }
                }
                if (vm.canFlag) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(alert, { alert = it })
                    Text(stringResource(R.string.profile_tag_is_alert))
                }
                err?.takeIf { it.field == null }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    err = vm.addTag(TagInput(label, color, alert))
                    if (err == null) { label = ""; alert = false }
                }
            }) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun EmergencyBlock(state: LoadState<EmergencyInfo?>, vm: PatientProfileExtrasViewModel) {
    var editIds by remember { mutableStateOf(false) }
    var editDirectives by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
        SectionHeading(stringResource(R.string.profile_emergency_title))
        when (state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(state.message)
            is LoadState.Ready -> {
                val e = state.value
                NeuCard(Modifier.fillMaxWidth()) {
                    LabeledValue(stringResource(R.string.profile_national_id), if (reveal) e?.nationalId else PatientIdentifiers.mask(e?.nationalId))
                    LabeledValue(stringResource(R.string.profile_passport), if (reveal) e?.passportNumber else PatientIdentifiers.mask(e?.passportNumber))
                    LabeledValue(stringResource(R.string.profile_language), e?.preferredLanguage)
                    LabeledValue(
                        stringResource(R.string.profile_organ_donor),
                        e?.organDonor?.let { stringResource(if (it) R.string.profile_yes else R.string.profile_no) },
                    )
                    Row {
                        if (e?.nationalId != null || e?.passportNumber != null) {
                            TextButton(onClick = { reveal = !reveal }) { Text(stringResource(if (reveal) R.string.profile_hide_ids else R.string.profile_show_ids)) }
                        }
                        if (vm.canEditDemo) TextButton(onClick = { editIds = true }) { Text(stringResource(R.string.profile_edit)) }
                    }
                }
                NeuCard(Modifier.fillMaxWidth()) {
                    LabeledValue(stringResource(R.string.profile_directive), (e?.advanceDirective ?: AdvanceDirective.NOT_RECORDED).label)
                    e?.directiveNotes?.let { Muted(it) }
                    LabeledValue(stringResource(R.string.profile_critical_alert), e?.criticalAlert)
                    if (vm.canWriteClinical) TextButton(onClick = { editDirectives = true }) { Text(stringResource(R.string.profile_edit)) }
                }
                if (editIds) IdentifiersDialog(e, vm) { editIds = false }
                if (editDirectives) DirectivesDialog(e, vm) { editDirectives = false }
            }
        }
    }
}

@Composable
private fun IdentifiersDialog(e: EmergencyInfo?, vm: PatientProfileExtrasViewModel, onDismiss: () -> Unit) {
    var nid by remember { mutableStateOf(e?.nationalId.orEmpty()) }
    var passport by remember { mutableStateOf(e?.passportNumber.orEmpty()) }
    var lang by remember { mutableStateOf(e?.preferredLanguage.orEmpty()) }
    var donor by remember { mutableStateOf(e?.organDonor) }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_emergency_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(stringResource(R.string.profile_national_id), nid, { nid = it }, error = err.forField("nationalId"))
                FormField(stringResource(R.string.profile_passport), passport, { passport = it }, error = err.forField("passportNumber"))
                FormField(stringResource(R.string.profile_language), lang, { lang = it }, error = err.forField("text"))
                Text(stringResource(R.string.profile_organ_donor), style = MediNestTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(donor == null, { donor = null }, { Text(stringResource(R.string.profile_unknown)) })
                    FilterChip(donor == true, { donor = true }, { Text(stringResource(R.string.profile_yes)) })
                    FilterChip(donor == false, { donor = false }, { Text(stringResource(R.string.profile_no)) })
                }
                err?.takeIf { it.field == null }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { err = vm.saveIdentifiers(IdentifiersInput(nid, passport, lang, donor)); if (err == null) onDismiss() } }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DirectivesDialog(e: EmergencyInfo?, vm: PatientProfileExtrasViewModel, onDismiss: () -> Unit) {
    var directive by remember { mutableStateOf(e?.advanceDirective ?: AdvanceDirective.NOT_RECORDED) }
    var notes by remember { mutableStateOf(e?.directiveNotes.orEmpty()) }
    var alert by remember { mutableStateOf(e?.criticalAlert.orEmpty()) }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_directive)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AdvanceDirective.entries.forEach { d ->
                    FilterChip(directive == d, { directive = d }, { Text(d.label) })
                }
                FormField(stringResource(R.string.profile_directive_notes), notes, { notes = it }, singleLine = false)
                FormField(stringResource(R.string.profile_critical_alert), alert, { alert = it }, singleLine = false)
                Muted(stringResource(R.string.profile_critical_alert_hint))
                err?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = { scope.launch { err = vm.saveDirectives(DirectiveInput(directive, notes, alert)); if (err == null) onDismiss() } }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SurgicalBlock(vm: PatientProfileExtrasViewModel) {
    val state by vm.surgical.collectAsStateWithLifecycle()
    var add by remember { mutableStateOf(false) }
    val canWrite = vm.canWriteClinical || vm.canRecordVitals
    Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.profile_surgical_title), Modifier.weight(1f))
            if (canWrite) TextButton(onClick = { add = true }) { Text(stringResource(R.string.add)) }
        }
        when (val st = state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) Muted(stringResource(R.string.profile_surgical_empty)) else st.value.forEach { s ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Text(s.procedure, style = MediNestTheme.typography.titleSmall)
                    Muted(listOfNotNull(s.performedOn?.toString(), s.facility).joinToString(" · ").ifEmpty { stringResource(R.string.profile_date_unknown) })
                    s.complications?.let { Text(stringResource(R.string.profile_complications) + ": " + it, style = MediNestTheme.typography.bodySmall) }
                    s.notes?.let { Muted(it) }
                    if (vm.canWriteClinical) TextButton(onClick = { vm.markSurgicalError(s.id) }) { Text(stringResource(R.string.profile_entered_in_error)) }
                }
            }
        }
    }
    if (add) {
        var procedure by remember { mutableStateOf("") }
        var date by remember { mutableStateOf("") }
        var facility by remember { mutableStateOf("") }
        var complications by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<FormError?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { add = false },
            title = { Text(stringResource(R.string.profile_surgical_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField(stringResource(R.string.profile_procedure), procedure, { procedure = it }, error = err.forField("procedure"))
                    DateField(stringResource(R.string.profile_procedure_date), date, { date = it }, error = err.forField("performedOn"))
                    FormField(stringResource(R.string.profile_facility), facility, { facility = it })
                    FormField(stringResource(R.string.profile_complications), complications, { complications = it }, singleLine = false)
                    FormField(stringResource(R.string.profile_notes), notes, { notes = it }, singleLine = false)
                    err?.takeIf { it.field == null || it.field == "text" }?.let { ErrorState(it.message) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val parsed = date.trim().takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        err = if (date.isNotBlank() && parsed == null) FormError("performedOn", "Use the date picker")
                        else vm.addSurgical(SurgicalInput(procedure, parsed, facility, complications, notes))
                        if (err == null) add = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { add = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SocialBlock(vm: PatientProfileExtrasViewModel) {
    val state by vm.social.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf(false) }
    val canWrite = vm.canWriteClinical || vm.canRecordVitals
    Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.profile_social_title), Modifier.weight(1f))
            if (canWrite) TextButton(onClick = { edit = true }) { Text(stringResource(R.string.profile_edit)) }
        }
        when (val st = state) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> {
                val h = st.value
                if (h == null) Muted(stringResource(R.string.profile_social_empty)) else NeuCard(Modifier.fillMaxWidth()) {
                    LabeledValue(stringResource(R.string.profile_smoking), h.smoking.label + (h.packYears?.let { " · $it pack-years" } ?: ""))
                    LabeledValue(stringResource(R.string.profile_alcohol), h.alcohol.label)
                    LabeledValue(stringResource(R.string.profile_substances), h.substanceUse)
                    LabeledValue(stringResource(R.string.profile_occupation), h.occupation)
                    LabeledValue(stringResource(R.string.profile_activity), h.physicalActivity)
                    LabeledValue(stringResource(R.string.profile_diet), h.diet)
                    LabeledValue(stringResource(R.string.profile_living), h.livingSituation)
                }
                if (edit) SocialDialog(h, vm) { edit = false }
            }
        }
    }
}

@Composable
private fun SocialDialog(h: SocialHistory?, vm: PatientProfileExtrasViewModel, onDismiss: () -> Unit) {
    var smoking by remember { mutableStateOf(h?.smoking ?: SmokingStatus.UNKNOWN) }
    var packYears by remember { mutableStateOf(h?.packYears?.toString().orEmpty()) }
    var alcohol by remember { mutableStateOf(h?.alcohol ?: AlcoholUse.UNKNOWN) }
    var substances by remember { mutableStateOf(h?.substanceUse.orEmpty()) }
    var occupation by remember { mutableStateOf(h?.occupation.orEmpty()) }
    var activity by remember { mutableStateOf(h?.physicalActivity.orEmpty()) }
    var diet by remember { mutableStateOf(h?.diet.orEmpty()) }
    var living by remember { mutableStateOf(h?.livingSituation.orEmpty()) }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_social_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.profile_smoking), style = MediNestTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmokingStatus.entries.forEach { v -> FilterChip(smoking == v, { smoking = v }, { Text(v.label) }) }
                }
                if (smoking == SmokingStatus.CURRENT || smoking == SmokingStatus.FORMER) {
                    FormField(stringResource(R.string.profile_pack_years), packYears, { packYears = it }, error = err.forField("packYears"))
                }
                Text(stringResource(R.string.profile_alcohol), style = MediNestTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AlcoholUse.entries.forEach { v -> FilterChip(alcohol == v, { alcohol = v }, { Text(v.label) }) }
                }
                FormField(stringResource(R.string.profile_substances), substances, { substances = it })
                FormField(stringResource(R.string.profile_occupation), occupation, { occupation = it })
                FormField(stringResource(R.string.profile_activity), activity, { activity = it })
                FormField(stringResource(R.string.profile_diet), diet, { diet = it })
                FormField(stringResource(R.string.profile_living), living, { living = it })
                err?.takeIf { it.field != "packYears" }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val py = if (smoking == SmokingStatus.CURRENT || smoking == SmokingStatus.FORMER) packYears else ""
                    err = vm.saveSocial(SocialHistoryInput(smoking, py, alcohol, substances, occupation, activity, diet, living))
                    if (err == null) onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
