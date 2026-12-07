package com.medinest.professional.feature.pediatric

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.BarChart
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.DateTimeField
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
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ActiveSleepTimer
import com.medinest.professional.core.model.Analytics
import com.medinest.professional.core.model.CountBucket
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.PediatricStats
import com.medinest.professional.core.model.SleepKind
import com.medinest.professional.core.model.SleepLog
import com.medinest.professional.core.model.SleepQuality
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val SLEEP_DAY_FMT = DateTimeFormatter.ofPattern("EEE")

@Composable
fun SleepTrackingSection(vm: PediatricViewModel = hiltViewModel()) {
    val sleep by vm.sleep.collectAsStateWithLifecycle()
    val timer by vm.sleepTimer.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var stopPrompt by remember { mutableStateOf(false) }
    val list = (sleep as? LoadState.Ready)?.value.orEmpty()
    val now = Instant.now()
    val summary = PediatricStats.sleepSummary24h(list, now)
    val zone = ZoneId.systemDefault()
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        // Active sleep timer ring card (Image 2 inspired, rendered in Ocean/Mint/Rose glass)
        SleepTimerCard(
            timer = timer,
            canRecord = vm.canRecord,
            onStart = { kind -> vm.startSleepTimer(kind, EntrySource.CAREGIVER) },
            onStop = { stopPrompt = true },
            onCancel = vm::cancelSleepTimer,
        )

        // Day / Night / Wake overview cards
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatCard(
                stringResource(R.string.day_sleep_24h),
                "${summary.dayMinutes / 60}h ${summary.dayMinutes % 60}m",
                Icons.Filled.Star,
                MediNestTheme.colors.iconChipBlue,
                Modifier.weight(1f),
            )
            StatCard(
                stringResource(R.string.night_sleep_24h),
                "${summary.nightMinutes / 60}h ${summary.nightMinutes % 60}m",
                Icons.Filled.Star,
                MediNestTheme.colors.iconChipPurple,
                Modifier.weight(1f),
            )
            StatCard(
                stringResource(R.string.wake_periods_24h),
                summary.wakeEvents.toString(),
                Icons.Filled.DateRange,
                MediNestTheme.colors.iconChipOrange,
                Modifier.weight(1f),
            )
        }

        // 7-day deterministic sleep trend chart
        val today = LocalDate.now(zone)
        val from = today.minusDays(6)
        val perDay = remember(list, today) {
            Analytics.sleepMinutesPerDay(
                list.filter { it.kind != SleepKind.WAKE_PERIOD }.map { it.start to it.end },
                zone,
            )
        }
        val buckets = remember(perDay, from, today) {
            (0L..6L).map { offset ->
                val d = from.plusDays(offset)
                val hoursRounded = ((perDay[d] ?: 0L) / 60.0).roundToInt()
                CountBucket(d, hoursRounded)
            }
        }
        if (buckets.any { it.count > 0 }) {
            NeuCard(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.sleep_trend_7d))
                BarChart(buckets, SLEEP_DAY_FMT, unitLabel = "h")
            }
        }

        if (vm.canRecord) {
            MediNestButton(stringResource(R.string.log_sleep), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }

        SectionHeading(stringResource(R.string.history))
        when (val st = sleep) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
            } else {
                st.value.forEach { s ->
                    SleepLogCard(s, vm.canRecord) { vm.inError("sleep", s.id) }
                }
            }
        }
    }

    if (adding) {
        AddSleepDialog(
            onDismiss = { adding = false },
            onSubmit = { start, end, kind, wakes, quality, source, notes ->
                vm.addSleep(start, end, kind, notes, wakes, quality, source)
            },
        )
    }

    if (stopPrompt) {
        var wakes by remember { mutableStateOf("") }
        var quality by remember { mutableStateOf<SleepQuality?>(SleepQuality.RESTFUL) }
        var err by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        GlassAlertDialog(
            onDismissRequest = { stopPrompt = false },
            title = { Text(stringResource(R.string.stop_and_save)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                    FormField(stringResource(R.string.wake_count_label), wakes, { wakes = it })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SleepQuality.entries.forEach { q -> FilterChip(q == quality, { quality = q }, { Text(q.label) }) }
                    }
                    err?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val e = vm.stopSleepTimer(wakes.trim().toIntOrNull(), quality)
                        if (e == null) stopPrompt = false else err = e.message
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { stopPrompt = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SleepTimerCard(
    timer: ActiveSleepTimer?,
    canRecord: Boolean,
    onStart: (SleepKind) -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit,
) {
    var elapsed by remember(timer) { mutableStateOf(Duration.ZERO) }
    LaunchedEffect(timer) {
        while (timer != null) {
            elapsed = Duration.between(timer.startedAt, Instant.now()).coerceAtLeast(Duration.ZERO)
            delay(1_000L)
        }
    }
    val sp = MediNestTheme.spacing
    val track = MediNestTheme.scheme.outlineVariant.copy(alpha = 0.35f)
    val arcBrush = Brush.sweepGradient(BrandGradients.Primary + BrandGradients.Accent)

    GlassPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                val sweep = if (timer == null) 0f else ((elapsed.toMinutes() % 720) / 720f).coerceIn(0.05f, 1f) * 360f
                Canvas(Modifier.size(88.dp)) {
                    drawArc(track, 0f, 360f, useCenter = false, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
                    if (timer != null) {
                        drawArc(arcBrush, -90f, sweep, useCenter = false, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
                val h = elapsed.toHours()
                val m = elapsed.toMinutes() % 60
                val s = elapsed.seconds % 60
                Text(
                    if (timer != null) "%02d:%02d:%02d".format(h, m, s) else "00:00",
                    style = MediNestTheme.typography.titleSmall,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                Text(stringResource(R.string.sleep_timer_title), style = MediNestTheme.typography.titleMedium)
                if (timer != null) {
                    StatusChip("${timer.kind.label} · ${timer.source.label}", ClinicalStatus.Info)
                    if (canRecord) {
                        Row(horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                            MediNestButton(stringResource(R.string.stop_and_save), onStop, kind = ButtonKind.Primary)
                            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.sleep_24h) + " tracking",
                        style = MediNestTheme.typography.bodySmall,
                        color = MediNestTheme.scheme.onSurfaceVariant,
                    )
                    if (canRecord) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                            MediNestButton(stringResource(R.string.start_nap), { onStart(SleepKind.NAP) }, kind = ButtonKind.Secondary)
                            MediNestButton(stringResource(R.string.start_night_sleep), { onStart(SleepKind.NIGHT) }, kind = ButtonKind.Secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepLogCard(s: SleepLog, canFlag: Boolean, onError: () -> Unit) {
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val durText = if (s.kind == SleepKind.WAKE_PERIOD && s.minutes == 0L) "Awake event" else "${s.minutes / 60}h ${s.minutes % 60}m"
                Text("${s.kind.label} · $durText", style = MediNestTheme.typography.titleSmall)
                Text("${DATE_TIME.format(s.start)} → ${DATE_TIME.format(s.end)}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                val extras = listOfNotNull(
                    s.quality?.label,
                    s.wakeCount?.takeIf { it > 0 }?.let { "$it wakes" },
                    s.source.label,
                    s.notes,
                ).joinToString(" · ")
                if (extras.isNotBlank()) Text(extras, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            if (canFlag) TextButton(onClick = onError) { Text(stringResource(R.string.entered_in_error)) }
        }
    }
}

@Composable
private fun AddSleepDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (start: String, end: String, kind: SleepKind, wakes: Int?, quality: SleepQuality?, source: EntrySource, notes: String) -> FormError?,
) {
    var start by remember { mutableStateOf(nowInput()) }
    var end by remember { mutableStateOf(nowInput()) }
    var kind by remember { mutableStateOf(SleepKind.NAP) }
    var wakes by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf<SleepQuality?>(null) }
    var source by remember { mutableStateOf(EntrySource.CAREGIVER) }
    var notes by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.log_sleep)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SleepKind.entries.forEach { k -> FilterChip(k == kind, { kind = k }, { Text(k.label) }) }
                }
                DateTimeField(stringResource(R.string.sleep_start), start, { start = it })
                DateTimeField(stringResource(R.string.wake_up), end, { end = it })
                if (kind != SleepKind.WAKE_PERIOD) {
                    FormField(stringResource(R.string.wake_count_label), wakes, { wakes = it })
                    Text(stringResource(R.string.sleep_quality_label), style = MediNestTheme.typography.labelSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SleepQuality.entries.forEach { q -> FilterChip(q == quality, { quality = if (quality == q) null else q }, { Text(q.label) }) }
                    }
                }
                Text(stringResource(R.string.entry_source_label), style = MediNestTheme.typography.labelSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(EntrySource.CAREGIVER, EntrySource.CLINICIAN).forEach { src ->
                        FilterChip(src == source, { source = src }, { Text(src.label) })
                    }
                }
                FormField(stringResource(R.string.observations), notes, { notes = it })
                error?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val e = onSubmit(start, end, kind, wakes.trim().toIntOrNull(), quality, source, notes)
                    saving = false
                    if (e == null) onDismiss() else error = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
