package com.medinest.professional.feature.patients

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.List
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.ActivityRepository
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.IconBadge
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ActivityGroup
import com.medinest.professional.core.model.ActivityItem
import com.medinest.professional.core.model.ActivityKind
import com.medinest.professional.core.model.AlertPrefs
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.MedicationReminder
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val repo: ActivityRepository,
    private val meds: com.medinest.professional.core.database.dao.MedicationDao,
    sessions: SessionManager,
    savedState: SavedStateHandle,
) : ViewModel() {
    val patientId: String = savedState.get<String>("patientId").orEmpty()
    val canRecordDose = sessions.current()?.let { it.has(Permission.PRESCRIBE) || it.has(Permission.RECORD_VITALS) } == true
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private fun <T> kotlinx.coroutines.flow.Flow<T>.safe(initial: T) =
        catch { e -> _error.value = e.toFormError().message; emit(initial) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initial)

    val feed = repo.feed(patientId).safe(emptyList())
    val today = repo.today(patientId).safe(emptyList())
    val reminders = repo.reminders(patientId).safe(emptyList())
    val prefs = repo.prefs(patientId).safe(null)
    val activeMeds = kotlinx.coroutines.flow.flow { emit(meds.activeMedications(patientId).map { it.id to it.medicineName }) }.safe(emptyList())

    private fun act(block: suspend () -> Unit) = viewModelScope.launch {
        _error.value = null
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { _error.value = e.toFormError().message }
    }

    fun dose(slot: DoseSlot, given: Boolean) = act { repo.recordDose(slot, patientId, given) }
    fun doseOutcome(slot: DoseSlot, outcome: com.medinest.professional.core.model.DoseOutcome) = act { repo.recordDoseOutcome(slot, patientId, outcome) }
    fun setReminder(medicationId: String, times: List<LocalTime>) = act { repo.setReminder(patientId, medicationId, times) }
    fun savePrefs(p: AlertPrefs) = act { repo.savePrefs(patientId, p) }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val TIMELINE_KINDS = setOf(ActivityKind.CONSULT, ActivityKind.LAB, ActivityKind.DOCUMENT, ActivityKind.MEDICINE, ActivityKind.VACCINE, ActivityKind.AI, ActivityKind.APPOINTMENT, ActivityKind.GROWTH)
private val PRESET_TIMES = listOf(6, 8, 10, 12, 14, 16, 18, 20, 22).map { LocalTime.of(it, 0) }

/** Activity feed for one patient: today's medicines, alerts, and everything recorded, newest first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityTab(openDailyReport: () -> Unit = {}, vm: ActivityViewModel = hiltViewModel()) {
    val feed by vm.feed.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var asTimeline by rememberSaveable { mutableStateOf(false) }
    var showAlerts by remember { mutableStateOf(false) }
    var showReminders by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing
    val zone = ZoneId.systemDefault()
    val now = Instant.now()

    Column(Modifier.fillMaxWidth().padding(top = sp.md), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        error?.let { ErrorState(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            MediNestButton(stringResource(if (prefs?.muted == false) R.string.alerts_on else R.string.alerts_set), { showAlerts = true },
                Modifier.weight(1f), kind = ButtonKind.Secondary, icon = Icons.Filled.Notifications)
            MediNestButton(stringResource(R.string.daily_report_short), openDailyReport, Modifier.weight(1f), kind = ButtonKind.Secondary, icon = Icons.Filled.List)
        }
        if (vm.canRecordDose) Row {
            MediNestButton(stringResource(R.string.reminders_set), { showReminders = true }, Modifier.weight(1f), kind = ButtonKind.Secondary, icon = Icons.Filled.DateRange)
        }

        if (today.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth().staggeredEnter(0).animateContentSize()) {
            SectionHeading(stringResource(R.string.medicines_today))
            today.forEach { d ->
                val due = d.isDue(now)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    Text(TIME.format(d.at.atZone(zone)), style = MediNestTheme.clinicalType.medicalValue.copy(fontSize = MediNestTheme.typography.titleSmall.fontSize),
                        color = if (due) MediNestTheme.colors.warning else MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
                    Text(d.medicine, Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                    when {
                        d.parsedOutcome == com.medinest.professional.core.model.DoseOutcome.TAKEN -> Text(stringResource(R.string.dose_taken), color = MediNestTheme.colors.success, style = MediNestTheme.typography.labelLarge)
                        d.parsedOutcome == com.medinest.professional.core.model.DoseOutcome.SKIPPED -> Text(stringResource(R.string.dose_skipped), color = MediNestTheme.scheme.onSurfaceVariant, style = MediNestTheme.typography.labelLarge)
                        d.parsedOutcome == com.medinest.professional.core.model.DoseOutcome.SNOOZED && !due -> Text(stringResource(R.string.dose_snoozed), color = MediNestTheme.colors.warning, style = MediNestTheme.typography.labelLarge)
                        due && vm.canRecordDose -> {
                            TextButton(onClick = { vm.doseOutcome(d, com.medinest.professional.core.model.DoseOutcome.SKIPPED) }) { Text(stringResource(R.string.dose_skip)) }
                            TextButton(onClick = { vm.doseOutcome(d, com.medinest.professional.core.model.DoseOutcome.SNOOZED) }) { Text(stringResource(R.string.dose_snooze)) }
                            TextButton(onClick = { vm.doseOutcome(d, com.medinest.professional.core.model.DoseOutcome.TAKEN) }) { Text(stringResource(R.string.dose_take)) }
                        }
                        else -> Text(stringResource(if (due) R.string.dose_due else R.string.dose_later), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
            FilterChip(filter == null, { filter = null }, { Text(stringResource(R.string.activity_all)) })
            ActivityGroup.entries.forEach { g -> FilterChip(filter == g.name, { filter = g.name }, { Text(stringResource(groupLabel(g))) }) }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(R.string.view_feed, R.string.view_timeline).forEachIndexed { i, label ->
                SegmentedButton(selected = asTimeline == (i == 1), onClick = { asTimeline = i == 1 },
                    shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(label)) }
            }
        }

        val shown = feed.filter { filter == null || it.kind.group.name == filter }
        if (shown.isEmpty()) EmptyState(stringResource(R.string.activity_empty_title), stringResource(R.string.activity_empty_body))
        if (asTimeline) {
            // Record history: the key clinical events only, as a timeline that draws itself in.
            val key = shown.filter { it.kind in TIMELINE_KINDS }.take(60)
            com.medinest.professional.core.designsystem.component.RecordTimeline(key, { kindStyle(it.kind).second }) { item ->
                Column {
                    Text(DAY.format(item.at.atZone(zone).toLocalDate()) + " · " + stringResource(kindLabel(item.kind)), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                    Text(pretty(item.title), style = MediNestTheme.typography.titleSmall)
                    detail(item)?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                }
            }
        } else {
            var lastDay: java.time.LocalDate? = null
            shown.forEachIndexed { i, item ->
                val day = item.at.atZone(zone).toLocalDate()
                if (day != lastDay) { Text(DAY.format(day), style = MediNestTheme.typography.labelLarge, color = MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.padding(top = sp.xs)); lastDay = day }
                ActivityRowCard(item, zone, Modifier.staggeredEnter((i + 1).coerceAtMost(10)))
            }
        }
    }

    if (showAlerts) AlertsDialog(prefs ?: AlertPrefs(), { vm.savePrefs(it); showAlerts = false }, { showAlerts = false })
    if (showReminders) {
        val active by vm.activeMeds.collectAsStateWithLifecycle()
        val reminders by vm.reminders.collectAsStateWithLifecycle()
        RemindersDialog(active, reminders, vm::setReminder) { showReminders = false }
    }
}

@Composable
fun ActivityRowCard(item: ActivityItem, zone: ZoneId, modifier: Modifier = Modifier, showPatient: Boolean = false, onClick: (() -> Unit)? = null) {
    val (icon, tint) = kindStyle(item.kind)
    NeuCard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            IconBadge(icon, tint)
            Column(Modifier.weight(1f)) {
                Text(
                    (if (showPatient && item.patientName != null) item.patientName + " · " else "") + stringResource(kindLabel(item.kind)),
                    style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant,
                )
                Text(pretty(item.title), style = MediNestTheme.typography.titleSmall)
                detail(item)?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
            }
            Text(TIME.format(item.at.atZone(zone)), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
        }
    }
}

private fun pretty(raw: String) = raw.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }

private fun detail(i: ActivityItem): String? = when (i.kind) {
    ActivityKind.FEED -> i.detail?.let { d -> d.toDoubleOrNull()?.let { "%.0f ml".format(it) } ?: pretty(d) }
    ActivityKind.SLEEP -> i.detail?.toLongOrNull()?.let { "${it / 60} h ${it % 60} min" }
    ActivityKind.HYDRATION -> i.detail?.toDoubleOrNull()?.let { "%.0f ml".format(it) }
    ActivityKind.PHYSICAL_ACTIVITY -> i.detail?.toIntOrNull()?.let { "$it min" }
    ActivityKind.VITAL, ActivityKind.GROWTH, ActivityKind.DIGESTION -> null
    else -> i.detail?.let(::pretty)
}

@Composable
private fun kindStyle(k: ActivityKind): Pair<ImageVector, Color> {
    val c = MediNestTheme.colors
    return when (k.group) {
        ActivityGroup.VISITS -> Icons.Filled.Edit to c.iconChipGreen
        ActivityGroup.MEDICINES -> Icons.Filled.Favorite to c.iconChipOrange
        ActivityGroup.REPORTS -> Icons.Filled.List to c.iconChipBlue
        ActivityGroup.AI -> Icons.Filled.Star to c.iconChipPurple
        ActivityGroup.CARE -> Icons.Filled.ThumbUp to MediNestTheme.scheme.primary
    }
}

private fun groupLabel(g: ActivityGroup) = when (g) {
    ActivityGroup.VISITS -> R.string.activity_visits
    ActivityGroup.MEDICINES -> R.string.activity_medicines
    ActivityGroup.REPORTS -> R.string.activity_reports
    ActivityGroup.AI -> R.string.activity_ai
    ActivityGroup.CARE -> R.string.activity_care
}

private fun kindLabel(k: ActivityKind) = when (k) {
    ActivityKind.CONSULT -> R.string.kind_consult
    ActivityKind.APPOINTMENT -> R.string.kind_appointment
    ActivityKind.CARE_PLAN -> R.string.kind_care_plan
    ActivityKind.MEDICINE -> R.string.kind_medicine
    ActivityKind.DOSE -> R.string.kind_dose
    ActivityKind.LAB -> R.string.kind_lab
    ActivityKind.DOCUMENT -> R.string.kind_document
    ActivityKind.AI -> R.string.kind_ai
    ActivityKind.VITAL -> R.string.kind_vital
    ActivityKind.FEED -> R.string.kind_feed
    ActivityKind.SLEEP -> R.string.kind_sleep
    ActivityKind.DIGESTION -> R.string.kind_digestion
    ActivityKind.VACCINE -> R.string.kind_vaccine
    ActivityKind.GROWTH -> R.string.kind_growth
    ActivityKind.NUTRITION -> R.string.kind_nutrition
    ActivityKind.HYDRATION -> R.string.kind_hydration
    ActivityKind.SYMPTOM -> R.string.kind_symptom
    ActivityKind.PHYSICAL_ACTIVITY -> R.string.kind_physical_activity
    ActivityKind.MATERNAL -> R.string.kind_maternal
    ActivityKind.WELLNESS -> R.string.kind_wellness
}

@Composable
private fun AlertsDialog(initial: AlertPrefs, onSave: (AlertPrefs) -> Unit, onDismiss: () -> Unit) {
    var p by remember { mutableStateOf(initial.copy(muted = false)) }
    var off by remember { mutableStateOf(initial.muted) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alerts_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                SwitchRow(stringResource(R.string.alerts_all), !off) { off = !it }
                SwitchRow(stringResource(R.string.alerts_meds), p.medications && !off, !off) { p = p.copy(medications = it) }
                SwitchRow(stringResource(R.string.refill_alerts), p.refillAlerts && !off, !off) { p = p.copy(refillAlerts = it) }
                SwitchRow(stringResource(R.string.alerts_reports), p.reports && !off, !off) { p = p.copy(reports = it) }
                SwitchRow(stringResource(R.string.alerts_feed), p.feedIntervalMin != null && !off, !off) { p = p.copy(feedIntervalMin = if (it) 180 else null) }
                if (p.feedIntervalMin != null && !off) Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                    listOf(120, 180, 240).forEach { m -> FilterChip(p.feedIntervalMin == m, { p = p.copy(feedIntervalMin = m) }, { Text(stringResource(R.string.hours_n, m / 60)) }) }
                }
                Text(stringResource(R.string.alerts_privacy), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(p.copy(muted = off)) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
        Switch(checked, onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindersDialog(active: List<Pair<String, String>>, current: List<MedicationReminder>, onSet: (String, List<LocalTime>) -> Unit, onDismiss: () -> Unit) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminders_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md)) {
                if (active.isEmpty()) Text(stringResource(R.string.reminders_no_meds))
                active.forEach { (id, name) ->
                    val chosen = current.firstOrNull { it.medicationId == id }?.takeIf { it.active }?.times.orEmpty()
                    Text(name, style = MediNestTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                        PRESET_TIMES.forEach { t ->
                            val on = t in chosen
                            FilterChip(on, { onSet(id, if (on) chosen - t else chosen + t) }, { Text(TIME.format(t)) })
                        }
                    }
                }
                Text(stringResource(R.string.reminders_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}
