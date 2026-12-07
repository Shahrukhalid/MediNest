package com.medinest.professional.core.designsystem.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.medinest.professional.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()

/**
 * A typed field (keeps keyboard entry and the screen's own validation) with a calendar button that opens the
 * Material date picker. Values stay in ISO format (yyyy-MM-dd) so existing parsing is unchanged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    FormField(label, value, onValueChange, modifier, error = error, enabled = enabled, trailing = {
        IconButton(onClick = { open = true }, enabled = enabled) { Icon(Icons.Filled.DateRange, stringResource(R.string.pick_date)) }
    })
    if (open) DatePickerSheet(parseDate(value), { d -> onValueChange(d.toString()) }, { open = false })
}

/** Date and time (yyyy-MM-dd HH:mm, device time zone): date picker, then time picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) {
    var step by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    FormField(label, value, onValueChange, modifier, error = error, enabled = enabled, trailing = {
        IconButton(onClick = { step = 1 }, enabled = enabled) { Icon(Icons.Filled.DateRange, stringResource(R.string.pick_date)) }
    })
    when (step) {
        1 -> DatePickerSheet(parseDate(value), { d -> picked = d; step = 2 }, { if (step == 1) step = 0 })
        2 -> TimePickerSheet(runCatching { LocalTime.parse(value.trim().drop(11)) }.getOrNull(), { t ->
            onValueChange("${picked ?: LocalDate.now()} ${t.format(TIME)}")
        }, { step = 0 })
    }
}

/** Time of day (HH:mm). */
@Composable
fun TimeField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    FormField(label, value, onValueChange, modifier, error = error, enabled = enabled, trailing = {
        IconButton(onClick = { open = true }, enabled = enabled) { Icon(Icons.Filled.DateRange, stringResource(R.string.pick_time)) }
    })
    if (open) TimePickerSheet(runCatching { LocalTime.parse(value.trim()) }.getOrNull(), { onValueChange(it.format(TIME)) }, { open = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerSheet(initial: LocalDate?, onPicked: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerSheet(initial: LocalTime?, onPicked: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val now = initial ?: LocalTime.now()
    val state = rememberTimePickerState(now.hour, now.minute, is24Hour = true)
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPicked(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(state) },
    )
}
