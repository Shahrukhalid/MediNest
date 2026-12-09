package com.medinest.professional.feature.pediatric

import androidx.compose.material.icons.filled.Face

import com.medinest.professional.core.designsystem.component.DateTimeField
import com.medinest.professional.core.designsystem.component.DateField
import com.medinest.professional.core.designsystem.component.TimeField
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import com.medinest.professional.core.model.EntrySource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.BreastSide
import com.medinest.professional.core.model.DigestionEvent
import com.medinest.professional.core.model.FeedType
import com.medinest.professional.core.model.GrowthIndicator
import com.medinest.professional.core.model.GrowthInput
import com.medinest.professional.core.model.GrowthPoint
import com.medinest.professional.core.model.LengthMethod
import com.medinest.professional.core.model.MilestoneDomain
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PediatricStats
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.SleepKind
import com.medinest.professional.core.model.StoolConsistency
import com.medinest.professional.core.model.VaccineStatus
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
private enum class Section(val label: Int) { GROWTH(R.string.ped_growth), FEEDING(R.string.ped_feeding), SLEEP(R.string.ped_sleep), DIGESTION(R.string.ped_digestion), VACCINES(R.string.ped_vaccines), MILESTONES(R.string.ped_milestones) }

@Composable
private fun <T> Chips(options: List<T>, selected: T?, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(label(o)) }) }
    }
}

@Composable
private fun <T> LoadList(state: LoadState<List<T>>, empty: String, item: @Composable (T) -> Unit) {
    when (state) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(state.message)
        is LoadState.Ready -> if (state.value.isEmpty()) Text(empty, color = MediNestTheme.scheme.onSurfaceVariant) else state.value.forEach { item(it) }
    }
}

/** Generic entry dialog: [content] draws fields; [submit] returns an error to show or null on success. */
@Composable
private fun EntryDialog(title: String, onDismiss: () -> Unit, submit: suspend () -> FormError?, content: @Composable () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                content()
                error?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch { val e = submit(); saving = false; if (e == null) onDismiss() else error = e.message }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PediatricTab(patient: Patient, vm: PediatricViewModel = hiltViewModel()) {
    var section by rememberSaveable { mutableStateOf(Section.GROWTH) }
    com.medinest.professional.core.designsystem.component.PageHero(
        stringResource(R.string.tab_pediatrics), androidx.compose.material.icons.Icons.Filled.Face,
        subtitle = com.medinest.professional.core.model.PatientAge.describe(patient.dateOfBirth, LocalDate.now()) + " · " + stringResource(R.string.peds_hero_sub),
        tone = com.medinest.professional.core.designsystem.component.HeroTones.Sunrise,
    )
    com.medinest.professional.core.designsystem.component.GlassTabs(Section.entries.map { stringResource(it.label) }, section.ordinal, { section = Section.entries[it] })
    when (section) {
        Section.GROWTH -> GrowthSection(patient, vm)
        Section.FEEDING -> FeedingSection(vm)
        Section.SLEEP -> SleepTrackingSection(vm)
        Section.DIGESTION -> DigestionSection(vm)
        Section.VACCINES -> VaccineSection(vm)
        Section.MILESTONES -> MilestoneSection(vm)
    }
}

// ---------------- Growth ----------------

@Composable
private fun GrowthSection(patient: Patient, vm: PediatricViewModel) {
    val growth by vm.growth.collectAsStateWithLifecycle()
    val ageDaysNow = java.time.temporal.ChronoUnit.DAYS.between(patient.dateOfBirth, LocalDate.now()).coerceAtLeast(0L)
    val availableIndicators = remember(ageDaysNow) {
        if (ageDaysNow <= WhoGrowth.MAX_DAY) listOf(
            GrowthIndicator.WEIGHT_FOR_AGE,
            GrowthIndicator.LENGTH_HEIGHT_FOR_AGE,
            GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE,
            GrowthIndicator.BMI_FOR_AGE_0_5,
        ) else listOfNotNull(
            GrowthIndicator.HEIGHT_FOR_AGE_5_19,
            GrowthIndicator.BMI_FOR_AGE_5_19,
            if (ageDaysNow <= WhoGrowth.MAX_DAY_WFA_2007) GrowthIndicator.WEIGHT_FOR_AGE_5_10 else null,
        )
    }
    var indicator by rememberSaveable { mutableStateOf(availableIndicators.first()) }
    if (indicator !in availableIndicators) indicator = availableIndicators.first()
    var adding by remember { mutableStateOf(false) }
    if (vm.canRecord) MediNestButton(stringResource(R.string.add_measurement), { adding = true }, Modifier.fillMaxWidth())
    patient.gestationalAgeWeeks?.takeIf { it < 37 && ageDaysNow < 730L }?.let { gw ->
        StatusChip(stringResource(R.string.prematurity_active_chip, gw), ClinicalStatus.Info)
    }
    Chips(availableIndicators, indicator, { it.label }) { indicator = it }
    val points = (growth as? LoadState.Ready)?.value.orEmpty()
    if (patient.sex != Sex.FEMALE && patient.sex != Sex.MALE) {
        StatusChip(stringResource(R.string.who_needs_sex), ClinicalStatus.Info)
    } else {
        GrowthChart(vm.who, patient.sex, indicator, points)
    }
    Text(WhoGrowth.SOURCE, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
    Text(stringResource(R.string.who_interpretation), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
    SectionHeading(stringResource(R.string.measurements))
    LoadList(growth, stringResource(R.string.none_recorded)) { g ->
        NeuCard(Modifier.fillMaxWidth()) {
            Text("${g.measuredOn.format(DAY)} · ${ageLabel(g.ageDays)}", style = MediNestTheme.typography.titleSmall)
            val bmi = if (g.weightKg != null && g.lengthCm != null && g.lengthCm > 0.0) {
                com.medinest.professional.core.model.Bmi.compute(g.weightKg, g.lengthCm)
            } else null
            val rows = buildList {
                g.weightKg?.let { w ->
                    val ind = if (g.ageDays <= WhoGrowth.MAX_DAY) GrowthIndicator.WEIGHT_FOR_AGE else GrowthIndicator.WEIGHT_FOR_AGE_5_10
                    add(ind to "${w} kg")
                }
                g.lengthCm?.let { l ->
                    val ind = if (g.ageDays <= WhoGrowth.MAX_DAY) GrowthIndicator.LENGTH_HEIGHT_FOR_AGE else GrowthIndicator.HEIGHT_FOR_AGE_5_19
                    add(ind to "${l} cm (${(g.lengthMethod ?: LengthMethod.RECUMBENT).name.lowercase()})")
                }
                g.headCm?.let { h -> add(GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE to "${h} cm") }
                bmi?.let { b ->
                    val ind = if (g.ageDays <= WhoGrowth.HCFA_MAX_DAY) GrowthIndicator.BMI_FOR_AGE_0_5 else GrowthIndicator.BMI_FOR_AGE_5_19
                    add(ind to "$b kg/m²")
                }
            }
            rows.forEach { (ind, v) ->
                val a = g.assessments[ind]
                Text(
                    "${ind.label}: $v" + (a?.let { " · z ${fmt2(it.zScore)} · P${fmt1(it.percentile)}" } ?: " · ${stringResource(R.string.not_assessed)}"),
                    style = MediNestTheme.typography.bodySmall,
                )
                a?.note?.let { Text(it, style = MediNestTheme.typography.labelSmall) }
            }
            if (vm.canRecord) TextButton(onClick = { vm.inError("growth", g.id) }) { Text(stringResource(R.string.entered_in_error)) }
        }
    }
    if (adding) {
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var w by remember { mutableStateOf("") }
        var l by remember { mutableStateOf("") }
        var method by remember { mutableStateOf(LengthMethod.RECUMBENT) }
        var h by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.add_measurement), { adding = false }, submit = {
            val d = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
                ?: return@EntryDialog FormError("measuredOn", "Use the format YYYY-MM-DD")
            vm.addGrowth(GrowthInput(d, w, l, method, h, notes))
        }) {
            DateField(stringResource(R.string.measured_on), date, { date = it })
            FormField("${stringResource(R.string.vital_weight)} (kg)", w, { w = it })
            FormField("${stringResource(R.string.length_height)} (cm)", l, { l = it })
            Chips(LengthMethod.entries, method, { stringResource(if (it == LengthMethod.RECUMBENT) R.string.recumbent else R.string.standing) }) { method = it }
            FormField("${stringResource(R.string.head_circumference)} (cm)", h, { h = it })
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}

private fun fmt1(v: Double) = String.format(Locale.ROOT, "%.1f", v)
private fun fmt2(v: Double) = String.format(Locale.ROOT, "%+.2f", v)

private fun ageLabel(days: Long): String = when {
    days < 31 -> "$days d"
    days < 731 -> "${fmt1(days / 30.4375)} mo"
    else -> "${days / 365} y ${((days % 365) / 30.4375).toInt()} m"
}

/**
 * WHO reference curves (−3, −2, median, +2, +3 SD) with the child's recorded values.
 * Every plotted point is a stored measurement; curves come only from the bundled WHO tables.
 */
@Composable
private fun GrowthChart(who: WhoGrowth, sex: Sex, indicator: GrowthIndicator, points: List<GrowthPoint>) {
    val (minDay, maxCoverDay) = when (indicator) {
        GrowthIndicator.WEIGHT_FOR_AGE, GrowthIndicator.LENGTH_HEIGHT_FOR_AGE -> 0L to WhoGrowth.MAX_DAY
        GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE, GrowthIndicator.BMI_FOR_AGE_0_5 -> 0L to WhoGrowth.HCFA_MAX_DAY
        GrowthIndicator.HEIGHT_FOR_AGE_5_19, GrowthIndicator.BMI_FOR_AGE_5_19 -> WhoGrowth.HCFA_MAX_DAY to WhoGrowth.MAX_DAY_19Y
        GrowthIndicator.WEIGHT_FOR_AGE_5_10 -> WhoGrowth.HCFA_MAX_DAY to WhoGrowth.MAX_DAY_WFA_2007
    }
    val values = points.mapNotNull { p ->
        val v = when (indicator) {
            GrowthIndicator.WEIGHT_FOR_AGE, GrowthIndicator.WEIGHT_FOR_AGE_5_10 -> p.weightKg
            GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, GrowthIndicator.HEIGHT_FOR_AGE_5_19 -> p.assessments[indicator]?.valueUsed ?: p.lengthCm
            GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE -> p.headCm
            GrowthIndicator.BMI_FOR_AGE_0_5, GrowthIndicator.BMI_FOR_AGE_5_19 ->
                if (p.weightKg != null && p.lengthCm != null && p.lengthCm > 0.0) com.medinest.professional.core.model.Bmi.compute(p.weightKg, p.lengthCm) else null
        }
        if (v != null && p.ageDays in minDay..maxCoverDay) p.ageDays to v else null
    }
    val maxDay = if (indicator.isMonthly) maxCoverDay else (values.maxOfOrNull { it.first }?.plus(120) ?: 365L).coerceIn(180L, maxCoverDay)
    val zs = listOf(-3.0, -2.0, 0.0, 2.0, 3.0)
    val step = if (indicator.isMonthly) 60L else 7L
    val curves = zs.map { z -> (minDay..maxDay step step).mapNotNull { d -> who.valueAt(indicator, sex, d, z)?.let { d to it } } }
    val allY = curves.flatten().map { it.second } + values.map { it.second }
    if (allY.isEmpty()) return
    val minY = allY.min()
    val maxY = allY.max()
    val spanX = (maxDay - minDay).coerceAtLeast(1L).toFloat()
    val line = MediNestTheme.scheme.outline
    val median = MediNestTheme.scheme.primary
    val point = MediNestTheme.colors.critical
    val text = MediNestTheme.scheme.onSurfaceVariant
    NeuCard(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(260.dp)) {
            val left = 36.dp.toPx(); val bottom = size.height - 20.dp.toPx()
            fun x(d: Long) = left + (size.width - left) * (d - minDay) / spanX
            fun y(v: Double) = (bottom - bottom * ((v - minY) / (maxY - minY).coerceAtLeast(0.01))).toFloat()
            curves.forEachIndexed { i, c ->
                val path = Path()
                c.forEachIndexed { j, (d, v) -> if (j == 0) path.moveTo(x(d), y(v)) else path.lineTo(x(d), y(v)) }
                val isMedian = zs[i] == 0.0
                drawPath(path, if (isMedian) median else line.copy(alpha = if (kotlin.math.abs(zs[i]) == 3.0) 0.5f else 0.8f), style = Stroke(width = if (isMedian) 3f else 2f))
            }
            values.forEach { (d, v) -> drawCircle(point, radius = 6f, center = Offset(x(d), y(v))) }
            val paint = android.graphics.Paint().apply { color = text.toArgb(); textSize = 26f; isAntiAlias = true }
            drawContext.canvas.nativeCanvas.apply {
                drawText(fmt1(maxY), 0f, 24f, paint)
                drawText(fmt1(minY), 0f, bottom, paint)
                val stepMonths = if (maxDay > 2000) 24 else if (maxDay > 900) 12 else 3
                var m = (minDay / 30.4375).toInt()
                while (m * 30.4375 <= maxDay) {
                    val label = if (m >= 24 && m % 12 == 0) "${m / 12}y" else "${m}m"
                    drawText(label, x((m * 30.4375).toLong()) - 10f, size.height - 2f, paint)
                    m += stepMonths
                }
            }
        }
        Text(stringResource(R.string.chart_legend, indicator.unit), style = MediNestTheme.typography.labelSmall)
    }
}

// ---------------- Feeding (Baby Care) ----------------

@Composable
private fun FeedingSection(vm: PediatricViewModel) {
    val feeding by vm.feeding.collectAsStateWithLifecycle()
    val prefs by vm.alertPrefs.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var remindersDialog by remember { mutableStateOf(false) }
    var typeFilter by rememberSaveable { mutableStateOf<FeedType?>(null) }
    val list = (feeding as? LoadState.Ready)?.value.orEmpty()
    val now = Instant.now()
    val stats = PediatricStats.feeding24h(list, now)
    val lastFeed = list.firstOrNull()
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(stringResource(R.string.feeds_24h), stats.count.toString(), Icons.Filled.Favorite, MediNestTheme.colors.iconChipOrange, Modifier.weight(1f))
        StatCard(stringResource(R.string.ml_24h), fmt1(stats.totalMl), Icons.Filled.Favorite, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(stringResource(R.string.baby_breast_min_24h), "${stats.breastMinutes} min", Icons.Filled.Favorite, MediNestTheme.colors.iconChipPurple, Modifier.weight(1f))
        StatCard(stringResource(R.string.baby_solids_24h), stats.solidsCount.toString(), Icons.Filled.Favorite, MediNestTheme.colors.iconChipGreen, Modifier.weight(1f))
    }
    if (lastFeed != null) {
        val elapsedMin = java.time.Duration.between(lastFeed.at, now).toMinutes().coerceAtLeast(0)
        val elapsedStr = if (elapsedMin >= 60) "${elapsedMin / 60}h ${elapsedMin % 60}m ago" else "${elapsedMin}m ago"
        StatusChip(stringResource(R.string.last_feed_ago, "$elapsedStr (${lastFeed.type.label})"), ClinicalStatus.Info)
    }
    Text(stringResource(R.string.feed_safety_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.canRecord) MediNestButton(stringResource(R.string.log_feeding), { adding = true }, Modifier.weight(1f))
        if (vm.canRecord) MediNestButton(stringResource(R.string.caregiver_reminders), {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            remindersDialog = true
        }, Modifier.weight(1f), kind = ButtonKind.Secondary)
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(typeFilter == null, { typeFilter = null }, { Text(stringResource(R.string.activity_all)) })
        FeedType.entries.forEach { t -> FilterChip(typeFilter == t, { typeFilter = t }, { Text(t.label) }) }
    }

    val shown = list.filter { typeFilter == null || it.type == typeFilter }
    when (feeding) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState((feeding as LoadState.Error).message)
        is LoadState.Ready -> if (shown.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else shown.forEach { f ->
            val unit = f.quantityUnit?.takeIf { it.isNotBlank() } ?: "ml"
            val parts = listOfNotNull(
                f.foodItem?.takeIf { it.isNotBlank() },
                f.durationMin?.let { "$it min" },
                f.quantityMl?.let { "${fmt1(it)} $unit" },
                f.source.label,
            ).joinToString(" · ")
            LogRow(
                "${f.type.label}${f.side?.let { " · ${it.name.lowercase()}" } ?: ""}" +
                    if (parts.isNotEmpty()) " · $parts" else "",
                DATE_TIME.format(f.at),
                f.notes,
                vm.canRecord,
            ) { vm.inError("feeding", f.id) }
        }
    }

    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var type by remember { mutableStateOf(FeedType.BREAST) }
        var side by remember { mutableStateOf<BreastSide?>(BreastSide.LEFT) }
        var dur by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("") }
        var unit by remember { mutableStateOf("ml") }
        var foodItem by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CAREGIVER) }
        var notes by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.log_feeding), { adding = false }, submit = {
            vm.addFeeding(at, type, side, dur, qty, notes, foodItem, unit, source)
        }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            Chips(FeedType.entries, type, { it.label }) {
                type = it
                unit = if (it == FeedType.SOLIDS) "g" else "ml"
            }
            if (type == FeedType.BREAST) Chips(BreastSide.entries, side, { it.name.lowercase() }) { side = it }
            if (type == FeedType.SOLIDS || type == FeedType.OTHER) {
                FormField(stringResource(R.string.food_item_label), foodItem, { foodItem = it })
            }
            FormField(stringResource(R.string.duration_min), dur, { dur = it })
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FormField(stringResource(R.string.quantity_ml), qty, { qty = it }, Modifier.weight(1f))
                FormField(stringResource(R.string.quantity_unit_label), unit, { unit = it }, Modifier.weight(1f))
            }
            Text(stringResource(R.string.entry_source_label), style = MediNestTheme.typography.labelSmall)
            Chips(listOf(EntrySource.CAREGIVER, EntrySource.CLINICIAN), source, { it.label }) { source = it }
            FormField(stringResource(R.string.observations), notes, { notes = it })
        }
    }

    if (remindersDialog) {
        var intervalMin by remember(prefs) { mutableStateOf(prefs?.feedIntervalMin) }
        var schedTimes by remember(prefs) { mutableStateOf(prefs?.feedingReminderTimes.orEmpty()) }
        var newTime by remember { mutableStateOf("08:00") }
        EntryDialog(stringResource(R.string.caregiver_reminders), { remindersDialog = false }, submit = {
            vm.saveFeedingReminders(intervalMin, schedTimes)
        }) {
            Text(stringResource(R.string.alerts_feed), style = MediNestTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(intervalMin == null, { intervalMin = null }, { Text("Off") })
                listOf(120, 180, 240, 360).forEach { m ->
                    FilterChip(intervalMin == m, { intervalMin = m }, { Text(stringResource(R.string.hours_n, m / 60)) })
                }
            }
            Text("Scheduled feeding times", style = MediNestTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                schedTimes.forEach { t ->
                    val lbl = "%02d:%02d".format(t.hour, t.minute)
                    FilterChip(true, { schedTimes = schedTimes - t }, { Text("$lbl ×") })
                }
            }
            TimeField(stringResource(R.string.add_time), newTime, { newTime = it })
            TextButton(onClick = {
                runCatching { java.time.LocalTime.parse(newTime.trim()) }.getOrNull()?.let { t ->
                    if (t !in schedTimes) schedTimes = (schedTimes + t).sorted()
                }
            }) { Text(stringResource(R.string.add_time)) }
        }
    }
}

@Composable
private fun LogRow(title: String, time: String, notes: String?, canFlag: Boolean, onError: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MediNestTheme.typography.bodyMedium)
            Text(time + (notes?.let { " · $it" } ?: ""), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
        if (canFlag) TextButton(onClick = onError) { Text(stringResource(R.string.entered_in_error)) }
    }
}

// ---------------- Digestion ----------------

@Composable
private fun DigestionSection(vm: PediatricViewModel) {
    val dig by vm.digestion.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val counts = PediatricStats.digestion24h((dig as? LoadState.Ready)?.value.orEmpty(), Instant.now()).counts
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatCard(stringResource(R.string.wet_24h), (counts[DigestionEvent.WET_DIAPER] ?: 0).toString(), Icons.Filled.Favorite, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
        StatCard(stringResource(R.string.stools_24h), ((counts[DigestionEvent.STOOL] ?: 0) + (counts[DigestionEvent.DIARRHEA] ?: 0)).toString(), Icons.Filled.Favorite, MediNestTheme.colors.iconChipOrange, Modifier.weight(1f))
    }
    if (vm.canRecord) MediNestButton(stringResource(R.string.log_digestion), { adding = true }, Modifier.fillMaxWidth())
    LoadList(dig, stringResource(R.string.none_recorded)) { d ->
        LogRow(d.event.label + listOfNotNull(d.consistency?.name?.lowercase(), d.color).joinToString(prefix = " · ").takeIf { d.consistency != null || d.color != null }.orEmpty(),
            DATE_TIME.format(d.at), d.notes, vm.canRecord) { vm.inError("digestion", d.id) }
    }
    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var event by remember { mutableStateOf(DigestionEvent.WET_DIAPER) }
        var cons by remember { mutableStateOf<StoolConsistency?>(null) }
        var color by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.log_digestion), { adding = false }, submit = { vm.addDigestion(at, event, cons, color, notes) }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            Chips(DigestionEvent.entries, event, { it.label }) { event = it }
            if (event == DigestionEvent.STOOL || event == DigestionEvent.DIARRHEA) {
                Chips(StoolConsistency.entries, cons, { it.name.lowercase() }) { cons = it }
                FormField(stringResource(R.string.stool_color), color, { color = it })
            }
            FormField(stringResource(R.string.observations), notes, { notes = it })
        }
    }
}

// ---------------- Vaccinations ----------------

@Composable
private fun VaccineSection(vm: PediatricViewModel) {
    val vac by vm.vaccinations.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var giving by remember { mutableStateOf<String?>(null) }
    Text(stringResource(R.string.vaccine_schedule_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
    if (vm.canRecord) MediNestButton(stringResource(R.string.add_vaccination), { adding = true }, Modifier.fillMaxWidth())
    if (vm.canRecord) {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var epiError by remember { mutableStateOf<String?>(null) }
        MediNestButton(stringResource(R.string.add_epi_schedule), { scope.launch { epiError = vm.addEpiSchedule()?.message } }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary)
        Text(stringResource(R.string.add_epi_schedule_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        epiError?.let { Text(it, color = MediNestTheme.colors.critical) }
    }
    LoadList(vac, stringResource(R.string.none_recorded)) { v ->
        NeuCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${v.vaccine}${v.dose?.let { " · $it" } ?: ""}", style = MediNestTheme.typography.titleSmall)
                    Text(
                        listOfNotNull(v.givenOn?.let { "given ${it.format(DAY)}" }, v.dueOn?.let { "due ${it.format(DAY)}" }, v.lot?.let { "lot $it" }, v.site).joinToString(" · "),
                        style = MediNestTheme.typography.bodySmall,
                    )
                }
                StatusChip(v.status.name.lowercase(), if (v.status == VaccineStatus.GIVEN) ClinicalStatus.Healthy else if (v.status == VaccineStatus.DUE) ClinicalStatus.Info else ClinicalStatus.FollowUp)
            }
            if (vm.canRecord && v.status != VaccineStatus.GIVEN) TextButton(onClick = { giving = v.id }) { Text(stringResource(R.string.mark_given)) }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var dose by remember { mutableStateOf("") }
        var status by remember { mutableStateOf(VaccineStatus.GIVEN) }
        var given by remember { mutableStateOf(LocalDate.now().toString()) }
        var due by remember { mutableStateOf("") }
        var lot by remember { mutableStateOf("") }
        var site by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.add_vaccination), { adding = false }, submit = {
            vm.addVaccination(name, dose, status, if (status == VaccineStatus.GIVEN) given else "", due, lot, site, notes)
        }) {
            FormField(stringResource(R.string.vaccine), name, { name = it })
            FormField(stringResource(R.string.dose_label), dose, { dose = it })
            Chips(VaccineStatus.entries, status, { it.name.lowercase() }) { status = it }
            if (status == VaccineStatus.GIVEN) DateField(stringResource(R.string.date_given), given, { given = it })
            DateField(stringResource(R.string.due_date), due, { due = it })
            FormField(stringResource(R.string.lot_number), lot, { lot = it })
            FormField(stringResource(R.string.site), site, { site = it })
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
    giving?.let { id ->
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var lot by remember { mutableStateOf("") }
        var site by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.mark_given), { giving = null }, submit = { vm.markGiven(id, date, lot, site) }) {
            DateField(stringResource(R.string.date_given), date, { date = it })
            FormField(stringResource(R.string.lot_number), lot, { lot = it })
            FormField(stringResource(R.string.site), site, { site = it })
        }
    }
}

// ---------------- Milestones ----------------

@Composable
private fun MilestoneSection(vm: PediatricViewModel) {
    val ms by vm.milestones.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    if (vm.canRecordMilestones) MediNestButton(stringResource(R.string.add_milestone), { adding = true }, Modifier.fillMaxWidth())
    LoadList(ms, stringResource(R.string.none_recorded)) { m ->
        NeuCard(Modifier.fillMaxWidth()) {
            Text(m.description, style = MediNestTheme.typography.titleSmall)
            Text("${m.domain.label} · ${m.achievedOn?.format(DAY) ?: stringResource(R.string.not_yet_observed)}", style = MediNestTheme.typography.bodySmall)
            m.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
        }
    }
    if (adding) {
        var domain by remember { mutableStateOf(MilestoneDomain.GROSS_MOTOR) }
        var desc by remember { mutableStateOf("") }
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var notes by remember { mutableStateOf("") }
        EntryDialog(stringResource(R.string.add_milestone), { adding = false }, submit = { vm.addMilestone(domain, desc, date, notes) }) {
            Chips(MilestoneDomain.entries, domain, { it.label }) { domain = it }
            FormField(stringResource(R.string.milestone_desc), desc, { desc = it })
            DateField(stringResource(R.string.achieved_on), date, { date = it })
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
    if (!vm.canRecordMilestones && (ms as? LoadState.Ready)?.value?.isEmpty() == true) EmptyState(stringResource(R.string.none_recorded), "")
}
