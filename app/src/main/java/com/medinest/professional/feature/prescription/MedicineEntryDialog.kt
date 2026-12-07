package com.medinest.professional.feature.prescription

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.CatalogMedicine
import com.medinest.professional.core.model.FREQUENCIES
import com.medinest.professional.core.model.PrescriptionItemInput
import com.medinest.professional.core.model.ROUTES
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Medicine entry with optional catalog lookup. [full] = prescription item (all fields required);
 * otherwise a lighter form for external / patient-reported medicines.
 */
@Composable
fun MedicineEntryDialog(
    title: String,
    full: Boolean,
    search: (suspend (String) -> List<CatalogMedicine>)?,
    onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
    onSubmit: suspend (PrescriptionItemInput) -> FormError?,
) {
    var m by remember { mutableStateOf(PrescriptionItemInput()) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<CatalogMedicine>>(emptyList()) }
    var error by remember { mutableStateOf<FormError?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun err(f: String) = error?.takeIf { it.field == f }?.message

    if (search != null) LaunchedEffect(query) {
        delay(250)
        results = if (query.length >= 2) search(query) else emptyList()
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (search != null) {
                    FormField(stringResource(R.string.search_catalog), query, { query = it })
                    results.forEach { c ->
                        Text(
                            "${c.name}${c.strength?.let { " $it" } ?: ""} — ${c.activeIngredient}",
                            style = MediNestTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().clickable {
                                m = m.copy(medicationId = c.id, medicineName = c.name, activeIngredient = c.activeIngredient,
                                    strength = c.strength.orEmpty(), route = c.defaultRoute ?: m.route)
                                query = ""; results = emptyList()
                            }.padding(vertical = 8.dp),
                        )
                    }
                }
                FormField(stringResource(R.string.f_medicine_name), m.medicineName, { m = m.copy(medicineName = it, medicationId = null) }, error = err("medicineName"), capitalization = KeyboardCapitalization.Words)
                FormField(stringResource(R.string.f_active_ingredient), m.activeIngredient, { m = m.copy(activeIngredient = it) }, error = err("activeIngredient"))
                FormField(stringResource(R.string.f_strength), m.strength, { m = m.copy(strength = it) })
                FormField(stringResource(R.string.f_dosage), m.dosage, { m = m.copy(dosage = it) }, error = err("dosage"))
                Text(stringResource(R.string.f_route), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ROUTES.forEach { r -> FilterChip(m.route == r, { m = m.copy(route = r) }, { Text(r) }) }
                }
                FormField(stringResource(R.string.f_frequency), m.frequency, { m = m.copy(frequency = it) }, error = err("frequency"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FREQUENCIES.forEach { f -> FilterChip(m.frequency == f, { m = m.copy(frequency = f) }, { Text(f) }) }
                }
                if (full) {
                    FormField(stringResource(R.string.f_duration), m.duration, { m = m.copy(duration = it) }, error = err("duration"))
                    FormField(stringResource(R.string.f_quantity), m.quantity, { m = m.copy(quantity = it) }, error = err("quantity"))
                    FormField(stringResource(R.string.f_instructions), m.instructions, { m = m.copy(instructions = it) }, singleLine = false)
                }
                extra?.invoke()
                error?.takeIf { it.field == null || it.field !in setOf("medicineName", "activeIngredient", "dosage", "frequency", "duration", "quantity") }
                    ?.let { Text(it.message, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    error = onSubmit(m)
                    saving = false
                    if (error == null) onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
