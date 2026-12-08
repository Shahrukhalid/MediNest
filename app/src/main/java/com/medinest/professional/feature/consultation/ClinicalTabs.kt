package com.medinest.professional.feature.consultation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Bmi
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.VitalReference
import com.medinest.professional.core.model.VitalType
import com.medinest.professional.feature.patients.LoadState
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())

@Composable
fun ConsultationsTab(openEncounter: (String) -> Unit, vm: PatientClinicalViewModel = hiltViewModel()) {
    val list by vm.encounters.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(opened) { opened?.let { openEncounter(it); vm.consumeOpened() } }

    if (vm.canStart) MediNestButton(stringResource(if (com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current) R.string.new_doctor_visit else R.string.new_consultation), vm::startEncounter, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
    message?.let { ErrorState(it) }
    when (val l = list) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(l.message)
        is LoadState.Ready -> if (l.value.isEmpty()) EmptyState(stringResource(if (com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current) R.string.no_doctor_visits else R.string.no_consultations), "")
        else l.value.forEach { e ->
            NeuCard(Modifier.fillMaxWidth(), onClick = { openEncounter(e.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.content.chiefComplaint.ifBlank { stringResource(R.string.no_complaint_yet) }, style = MediNestTheme.typography.titleSmall)
                        Text("${DATE_TIME.format(e.at)} · ${e.doctorName ?: "—"}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                    StatusChip(
                        stringResource(if (e.status == EncounterStatus.DRAFT) R.string.status_draft else R.string.status_finalized),
                        if (e.status == EncounterStatus.DRAFT) ClinicalStatus.FollowUp else ClinicalStatus.Healthy,
                    )
                }
            }
        }
    }
}

@Composable
fun VitalsTab(ageYears: Int, vm: PatientClinicalViewModel = hiltViewModel()) {
    val vitals by vm.vitals.collectAsStateWithLifecycle()
    var recording by remember { mutableStateOf(false) }
    var inError by remember { mutableStateOf<String?>(null) }
    val c = MediNestTheme.colors

    if (vm.canRecordVitals) MediNestButton(stringResource(R.string.record_vitals), { recording = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
    when (val v = vitals) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(v.message)
        is LoadState.Ready -> {
            val latest = v.value.groupBy { it.type }.mapValues { it.value.first() }
            if (latest.isEmpty()) EmptyState(stringResource(R.string.no_vitals), "") else {
                SectionHeading(stringResource(R.string.latest_readings))
                latest.values.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                        pair.forEach { r ->
                            Column(Modifier.weight(1f)) {
                                StatCard("${vitalLabel(r.type)} (${r.type.unit})", r.display, Icons.Filled.Favorite, c.iconChipGreen, Modifier.fillMaxWidth())
                                RangeChip(r, ageYears)
                            }
                        }
                        if (pair.size == 1) Column(Modifier.weight(1f)) {}
                    }
                }
                val w = latest[VitalType.WEIGHT]
                val h = latest[VitalType.HEIGHT]
                if (w != null && h != null) {
                    val bmi = Bmi.compute(w.value, h.value)
                    NeuCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.bmi_value, bmi.toString()), style = MediNestTheme.typography.titleSmall)
                        Text(
                            Bmi.adultCategory(bmi, ageYears) ?: stringResource(R.string.bmi_child_note),
                            style = MediNestTheme.typography.bodySmall,
                        )
                        Text(stringResource(R.string.bmi_basis), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
                Text(
                    if (ageYears < 18) com.medinest.professional.core.model.PediatricVitalReference.SOURCE else VitalReference.SOURCE,
                    style = MediNestTheme.typography.labelSmall,
                    color = MediNestTheme.scheme.onSurfaceVariant,
                )
                SectionHeading(stringResource(R.string.history))
                v.value.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${vitalLabel(r.type)}: ${r.display} ${r.type.unit}", style = MediNestTheme.typography.bodyMedium)
                            Text("${DATE_TIME.format(r.measuredAt)} · ${r.recordedByName ?: "—"}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        if (vm.canRecordVitals) TextButton(onClick = { inError = r.id }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }
    if (recording) RecordVitalsDialog(onDismiss = { recording = false }, onSubmit = { inputs, at -> vm.recordVitals(inputs, at) })
    inError?.let { id ->
        GlassAlertDialog(
            onDismissRequest = { inError = null },
            title = { Text(stringResource(R.string.entered_in_error)) },
            text = { Text(stringResource(R.string.entered_in_error_body)) },
            confirmButton = { TextButton(onClick = { vm.markVitalInError(id); inError = null }) { Text(stringResource(R.string.confirm)) } },
            dismissButton = { TextButton(onClick = { inError = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
