package com.medinest.professional.feature.consultation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.PediatricVitalReference
import com.medinest.professional.core.model.RangeStatus
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalReading
import com.medinest.professional.core.model.VitalReference
import com.medinest.professional.core.model.VitalType
import kotlinx.coroutines.launch
import java.time.Instant

@Composable
fun vitalLabel(t: VitalType): String = stringResource(
    when (t) {
        VitalType.BLOOD_PRESSURE -> R.string.vital_bp
        VitalType.HEART_RATE -> R.string.vital_hr
        VitalType.RESPIRATORY_RATE -> R.string.vital_rr
        VitalType.TEMPERATURE -> R.string.vital_temp
        VitalType.OXYGEN_SATURATION -> R.string.vital_spo2
        VitalType.WEIGHT -> R.string.vital_weight
        VitalType.HEIGHT -> R.string.vital_height
    },
)

/** Range cue next to a reading: adult ranges >= 18y; source-cited pediatric age bands < 18y (BP percentile unassessed). */
@Composable
fun RangeChip(r: VitalReading, ageYears: Int, ageMonths: Int = ageYears * 12) {
    if (ageYears < 18) {
        val cue = PediatricVitalReference.assess(r.type, r.value, ageMonths)
        when (cue.status) {
            RangeStatus.ABOVE -> StatusChip(stringResource(R.string.range_above_pediatric), ClinicalStatus.FollowUp)
            RangeStatus.BELOW -> StatusChip(stringResource(R.string.range_below_pediatric), ClinicalStatus.FollowUp)
            RangeStatus.WITHIN -> StatusChip(stringResource(R.string.range_within_pediatric), ClinicalStatus.Healthy)
            RangeStatus.NOT_ASSESSED -> if (r.type != VitalType.WEIGHT && r.type != VitalType.HEIGHT) {
                StatusChip(stringResource(R.string.range_not_assessed_child), ClinicalStatus.Info)
            }
        }
        if (cue.bandDescription.isNotBlank() && r.type != VitalType.WEIGHT && r.type != VitalType.HEIGHT) {
            Text(cue.bandDescription, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
        return
    }
    when (VitalReference.assess(r.type, r.value, r.value2, ageYears)) {
        RangeStatus.ABOVE -> StatusChip(stringResource(R.string.range_above), ClinicalStatus.FollowUp)
        RangeStatus.BELOW -> StatusChip(stringResource(R.string.range_below), ClinicalStatus.FollowUp)
        RangeStatus.WITHIN -> StatusChip(stringResource(R.string.range_within), ClinicalStatus.Healthy)
        RangeStatus.NOT_ASSESSED -> Unit
    }
}

/**
 * Entry form for one set of measurements. Blank fields are skipped; nothing is saved unless every
 * filled field passes plausibility checks, and the error is shown in the dialog.
 */
@Composable
fun RecordVitalsDialog(onDismiss: () -> Unit, onSubmit: suspend (List<VitalInput>, Instant) -> FormError?) {
    val values = remember { mutableStateMapOf<VitalType, String>() }
    var diastolic by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.record_vitals)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                VitalType.entries.forEach { t ->
                    if (t == VitalType.BLOOD_PRESSURE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            NumberField("${stringResource(R.string.systolic)} (${t.unit})", values[t].orEmpty(), { values[t] = it }, Modifier.weight(1f))
                            NumberField(stringResource(R.string.diastolic), diastolic, { diastolic = it }, Modifier.weight(1f))
                        }
                    } else {
                        NumberField("${vitalLabel(t)} (${t.unit})", values[t].orEmpty(), { values[t] = it }, Modifier.fillMaxWidth())
                    }
                }
                Text(stringResource(R.string.vitals_entry_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                error?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val inputs = VitalType.entries.mapNotNull { t ->
                    val v = values[t].orEmpty()
                    if (v.isBlank() && (t != VitalType.BLOOD_PRESSURE || diastolic.isBlank())) null
                    else VitalInput(t, v, if (t == VitalType.BLOOD_PRESSURE) diastolic else "")
                }
                saving = true
                scope.launch {
                    val e = onSubmit(inputs, Instant.now())
                    saving = false
                    if (e == null) onDismiss() else error = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    com.medinest.professional.core.designsystem.component.GlassTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(6)) },
        label = { Text(label, style = MediNestTheme.typography.bodySmall) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}
