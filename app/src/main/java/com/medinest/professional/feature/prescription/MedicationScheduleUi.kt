package com.medinest.professional.feature.prescription

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.BarChart
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.FilterChip
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.TimeChip
import com.medinest.professional.core.designsystem.component.TimeField
import com.medinest.professional.core.designsystem.component.glass
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.CountBucket
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.MealRelation
import com.medinest.professional.core.model.MedForm
import com.medinest.professional.core.model.MedicationReminder
import com.medinest.professional.core.model.MedicationScheduleType
import com.medinest.professional.core.model.MedicationStatus
import com.medinest.professional.core.model.PatientMedication
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE")
private val PRESET_MED_TIMES = listOf(7, 8, 9, 12, 14, 18, 20, 22).map { LocalTime.of(it, 0) }

@Composable
fun MedicationScheduleAndAdherenceSection(vm: PatientMedicationsViewModel) {
    val medsState by vm.medications.collectAsStateWithLifecycle()
    val slots by vm.scheduleSlots.collectAsStateWithLifecycle()
    val selectedDate by vm.selectedDate.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val adh7 by vm.adherence7d.collectAsStateWithLifecycle()
    val adh30 by vm.adherence30d.collectAsStateWithLifecycle()
    val dailyAdh by vm.dailyAdherence.collectAsStateWithLifecycle()
    val activeMeds = (medsState as? LoadState.Ready)?.value.orEmpty().filter { it.status == MedicationStatus.ACTIVE }
    val supply by vm.supplyDays.collectAsStateWithLifecycle()
    // Low by count (threshold) or by time (a week or less left at the scheduled rate).
    val lowSupply = activeMeds.filter { it.needsRefill || (supply[it.id] ?: Int.MAX_VALUE) <= 7 }

    var scheduleTarget by remember { mutableStateOf<PatientMedication?>(null) }
    var refillTarget by remember { mutableStateOf<PatientMedication?>(null) }
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val sp = MediNestTheme.spacing
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val today = LocalDate.now(zone)

    // Refill alerts banner
    if (lowSupply.isNotEmpty()) {
        GlassPanel(Modifier.fillMaxWidth()) {
            SectionHeading(stringResource(R.string.refill_alerts))
            Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                lowSupply.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        StatusChip(
                            "${m.medicineName} · ${stringResource(R.string.low_supply_badge, m.remainingDoses ?: 0)}" +
                                (supply[m.id]?.let { d -> " · " + androidx.compose.ui.res.pluralStringResource(R.plurals.supply_days_left, d, d) } ?: ""),
                            ClinicalStatus.FollowUp,
                            Modifier.weight(1f),
                        )
                        if (vm.canLogDose) {
                            TextButton(onClick = { refillTarget = m }) { Text(stringResource(R.string.log_refill)) }
                        }
                    }
                }
            }
        }
    }

    // Today's Pills / Schedule with 7-day calendar strip (Image 1 inspired)
    GlassPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.todays_pills), Modifier.weight(1f))
            if (vm.canLogDose && activeMeds.isNotEmpty()) {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    scheduleTarget = activeMeds.first()
                }) { Text(stringResource(R.string.schedule_reminder)) }
            }
        }

        val days = remember(today) { (-3L..3L).map { today.plusDays(it) } }
        Row(
            Modifier.fillMaxWidth().padding(vertical = sp.xs).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            days.forEach { d ->
                val isSelected = d == selectedDate
                Column(
                    Modifier
                        .clip(MediNestTheme.shapes.medium)
                        .then(
                            if (isSelected) Modifier.background(MediNestTheme.scheme.primary)
                            else Modifier.glass(MediNestTheme.shapes.medium),
                        )
                        .clickable { vm.selectDate(d) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        style = MediNestTheme.typography.labelSmall,
                        color = if (isSelected) Color.White else MediNestTheme.scheme.onSurfaceVariant,
                    )
                    Text(
                        d.dayOfMonth.toString(),
                        style = MediNestTheme.typography.titleSmall,
                        color = if (isSelected) Color.White else MediNestTheme.scheme.onSurface,
                    )
                }
            }
        }

        if (slots.isEmpty()) {
            EmptyState(stringResource(R.string.none_recorded), stringResource(R.string.reminders_note))
        } else {
            val grouped = slots.groupBy { bucketTitle(it.effectiveAt.atZone(zone).toLocalTime()) }
            grouped.forEach { (periodRes, list) ->
                Text(
                    stringResource(periodRes),
                    style = MediNestTheme.typography.labelLarge,
                    color = MediNestTheme.scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = sp.sm, bottom = sp.xs),
                )
                Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                    list.forEach { slot ->
                        DoseScheduleCard(
                            slot = slot,
                            zone = zone,
                            now = now,
                            canAct = vm.canLogDose && !selectedDate.isAfter(today),
                            onOutcome = { o -> vm.recordDose(slot, o) },
                        )
                    }
                }
            }
        }
    }

    // Adherence Analytics
    GlassPanel(Modifier.fillMaxWidth()) {
        SectionHeading(stringResource(R.string.adherence_7d))
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatCard(
                stringResource(R.string.adherence_7d),
                adh7?.adherencePercent?.let { "${it.roundToInt()}%" },
                Icons.Filled.CheckCircle,
                MediNestTheme.colors.iconChipGreen,
                Modifier.weight(1f),
            )
            StatCard(
                stringResource(R.string.adherence_30d),
                adh30?.adherencePercent?.let { "${it.roundToInt()}%" },
                Icons.Filled.DateRange,
                MediNestTheme.colors.iconChipBlue,
                Modifier.weight(1f),
            )
        }
        adh7?.let { s ->
            Text(
                "${stringResource(R.string.dose_taken)}: ${s.taken} · ${stringResource(R.string.dose_skipped)}: ${s.skipped} · ${stringResource(R.string.doses_missed)}: ${s.missed}",
                style = MediNestTheme.typography.bodySmall,
                color = MediNestTheme.scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = sp.xs),
            )
        }
        val buckets = dailyAdh.map { CountBucket(it.day, (it.percent ?: 0.0).roundToInt()) }
        if (dailyAdh.any { it.due > 0 }) {
            BarChart(buckets, DAY_LABEL, Modifier.padding(top = sp.sm), unitLabel = "%")
        }
    }

    scheduleTarget?.let { initialMed ->
        ScheduleReminderDialog(
            activeMeds = activeMeds,
            initialMed = initialMed,
            existingReminders = reminders,
            onDismiss = { scheduleTarget = null },
            onSave = { medId, times, schedType, days, interval, meal, form, doseLabel, snooze ->
                vm.saveReminderSchedule(medId, times, schedType, days, interval, meal, form, doseLabel, snooze)
            },
        )
    }

    refillTarget?.let { med ->
        LogRefillDialog(
            medication = med,
            onDismiss = { refillTarget = null },
            onSubmit = { added -> vm.logRefill(med.id, added) },
        )
    }
}

private fun bucketTitle(t: LocalTime): Int = when (t.hour) {
    in 5..11 -> R.string.morning
    in 12..16 -> R.string.afternoon
    in 17..20 -> R.string.evening
    else -> R.string.night
}

@Composable
private fun DoseScheduleCard(
    slot: DoseSlot,
    zone: ZoneId,
    now: Instant,
    canAct: Boolean,
    onOutcome: (DoseOutcome) -> Unit,
) {
    val sp = MediNestTheme.spacing
    val timeStr = HM.format(slot.effectiveAt.atZone(zone))
    val due = slot.isDue(now)
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(slot.medicine, style = MediNestTheme.typography.titleSmall)
                    TimeChip(timeStr)
                }
                val subtitle = listOfNotNull(
                    slot.medForm.label,
                    slot.doseLabel?.takeIf { it.isNotBlank() },
                    slot.mealRelation.takeIf { it != MealRelation.NONE }?.label,
                ).joinToString(" · ")
                Text(subtitle, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            when (slot.parsedOutcome) {
                DoseOutcome.TAKEN -> StatusChip(stringResource(R.string.dose_taken), ClinicalStatus.Healthy)
                DoseOutcome.SKIPPED -> StatusChip(stringResource(R.string.dose_skipped), ClinicalStatus.Info)
                DoseOutcome.SNOOZED -> if (!due) StatusChip("${stringResource(R.string.dose_snoozed)} $timeStr", ClinicalStatus.FollowUp)
                null -> Unit
            }
        }
        if (canAct && slot.isPendingAction() && (due || slot.parsedOutcome == null)) {
            Row(Modifier.padding(top = sp.xs), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                MediNestButton(stringResource(R.string.dose_take), { onOutcome(DoseOutcome.TAKEN) }, kind = ButtonKind.Primary)
                MediNestButton(stringResource(R.string.dose_snooze), { onOutcome(DoseOutcome.SNOOZED) }, kind = ButtonKind.Secondary)
                TextButton(onClick = { onOutcome(DoseOutcome.SKIPPED) }) { Text(stringResource(R.string.dose_skip)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleReminderDialog(
    activeMeds: List<PatientMedication>,
    initialMed: PatientMedication,
    existingReminders: List<MedicationReminder>,
    onDismiss: () -> Unit,
    onSave: suspend (
        medicationId: String,
        times: List<LocalTime>,
        scheduleType: MedicationScheduleType,
        daysOfWeek: Set<DayOfWeek>,
        intervalDays: Int?,
        mealRelation: MealRelation,
        medForm: MedForm,
        doseLabel: String,
        snoozeMinutes: Int,
    ) -> FormError?,
) {
    var medId by remember { mutableStateOf(initialMed.id) }
    val existing = existingReminders.firstOrNull { it.medicationId == medId }
    var times by remember(medId) { mutableStateOf(existing?.times.orEmpty()) }
    var schedType by remember(medId) { mutableStateOf(existing?.scheduleType ?: MedicationScheduleType.DAILY) }
    var days by remember(medId) { mutableStateOf(existing?.daysOfWeek.orEmpty()) }
    var intervalStr by remember(medId) { mutableStateOf((existing?.intervalDays ?: 2).toString()) }
    var meal by remember(medId) { mutableStateOf(existing?.mealRelation ?: MealRelation.NONE) }
    var form by remember(medId) { mutableStateOf(existing?.medForm ?: MedForm.PILL) }
    var doseLabel by remember(medId) { mutableStateOf(existing?.doseLabel ?: initialMed.dosage.orEmpty()) }
    var snooze by remember(medId) { mutableIntStateOf(existing?.snoozeMinutes ?: 15) }
    var customTime by remember { mutableStateOf("09:00") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.schedule_reminder)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    activeMeds.forEach { m -> FilterChip(m.id == medId, { medId = m.id }, { Text(m.medicineName) }) }
                }
                Text(stringResource(R.string.med_form), style = MediNestTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MedForm.entries.forEach { f -> FilterChip(f == form, { form = f }, { Text(f.label) }) }
                }
                FormField(stringResource(R.string.dose_label_hint), doseLabel, { doseLabel = it })
                Text(stringResource(R.string.meal_relation), style = MediNestTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MealRelation.entries.forEach { r -> FilterChip(r == meal, { meal = r }, { Text(r.label) }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MedicationScheduleType.entries.forEach { t -> FilterChip(t == schedType, { schedType = t }, { Text(t.label) }) }
                }
                if (schedType == MedicationScheduleType.WEEKDAYS) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.entries.forEach { d ->
                            val on = d in days
                            FilterChip(on, { days = if (on) days - d else days + d }, { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) })
                        }
                    }
                } else if (schedType == MedicationScheduleType.INTERVAL_DAYS) {
                    FormField(stringResource(R.string.interval_days_label), intervalStr, { intervalStr = it })
                }
                Text("Times", style = MediNestTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PRESET_MED_TIMES.forEach { t ->
                        val on = t in times
                        FilterChip(on, { times = if (on) times - t else (times + t).distinct().sorted() }, { Text(HM.format(t)) })
                    }
                }
                TimeField(stringResource(R.string.add_time), customTime, { customTime = it })
                TextButton(onClick = {
                    runCatching { LocalTime.parse(customTime.trim()) }.getOrNull()?.let { t ->
                        if (t !in times) times = (times + t).sorted()
                    }
                }) { Text(stringResource(R.string.add_time)) }
                Text(stringResource(R.string.snooze_minutes_label), style = MediNestTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(10, 15, 30, 60).forEach { m -> FilterChip(snooze == m, { snooze = m }, { Text("${m}m") }) }
                }
                Text(stringResource(R.string.reminders_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                error?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val e = onSave(
                        medId, times, schedType, days,
                        intervalStr.trim().toIntOrNull(), meal, form, doseLabel, snooze,
                    )
                    saving = false
                    if (e == null) onDismiss() else error = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun LogRefillDialog(
    medication: PatientMedication,
    onDismiss: () -> Unit,
    onSubmit: suspend (Int) -> FormError?,
) {
    var doses by remember { mutableStateOf("30") }
    var err by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.log_refill)}: ${medication.medicineName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FormField(stringResource(R.string.added_doses_label), doses, { doses = it })
                err?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val n = doses.trim().toIntOrNull()
                if (n == null || n <= 0) { err = "Enter a positive dose count"; return@TextButton }
                saving = true
                scope.launch {
                    val e = onSubmit(n)
                    saving = false
                    if (e == null) onDismiss() else err = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfigureRefillDialog(
    medication: PatientMedication,
    onDismiss: () -> Unit,
    onSubmit: suspend (Int?, Int?, Boolean) -> FormError?,
) {
    var enabled by remember { mutableStateOf(medication.refillAlertEnabled) }
    var remaining by remember { mutableStateOf(medication.remainingDoses?.toString().orEmpty()) }
    var threshold by remember { mutableStateOf((medication.refillThreshold ?: 5).toString()) }
    var err by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.configure_refill)}: ${medication.medicineName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.refill_alerts), Modifier.weight(1f))
                    Switch(enabled, { enabled = it })
                }
                FormField(stringResource(R.string.remaining_doses_label), remaining, { remaining = it }, enabled = enabled)
                FormField(stringResource(R.string.refill_threshold_label), threshold, { threshold = it }, enabled = enabled)
                err?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val e = onSubmit(remaining.trim().toIntOrNull(), threshold.trim().toIntOrNull(), enabled)
                    saving = false
                    if (e == null) onDismiss() else err = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
