package com.medinest.professional.feature.analytics

import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import com.medinest.professional.core.designsystem.component.DateField
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.data.ClinicAnalytics
import com.medinest.professional.core.data.TrendMetric
import com.medinest.professional.core.data.TrendResult
import com.medinest.professional.core.designsystem.component.BarChart
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.LineChart
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.fmtNum
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Analytics
import com.medinest.professional.core.model.Granularity
import com.medinest.professional.core.model.MedicationSpan
import com.medinest.professional.core.model.RangePreset
import com.medinest.professional.core.print.PrintBlock
import com.medinest.professional.core.print.TextDocumentPrinter
import com.medinest.professional.feature.patients.LoadState
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yy")
private val DAY_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

@Composable
private fun <T> ChipRow(options: List<T>, selected: T?, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(label(o)) }) }
    }
}

@Composable
fun PatientTrendsScreen(vm: PatientTrendsViewModel = hiltViewModel()) {
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        PatientTrendsContent(embedded = false, vm = vm)
    }
}

@Composable
fun PatientTrendsContent(embedded: Boolean = true, vm: PatientTrendsViewModel = hiltViewModel()) {
    val q by vm.query.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val labTests by vm.labTests.collectAsStateWithLifecycle()
    val meds by vm.meds.collectAsStateWithLifecycle()
    val patient by vm.patient.collectAsStateWithLifecycle()
    val zone by vm.zone.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        if (!embedded) {
            Text(stringResource(R.string.trends_title), style = MediNestTheme.clinicalType.pageTitle)
            patient?.let { Text("${it.fullName} · ${it.displayId}", style = MediNestTheme.typography.titleSmall) }
        }
        ChipRow(TrendMetric.entries, q.metric, { it.label }) { m -> vm.update { copy(metric = m, labTest = if (m == TrendMetric.LAB) labTest ?: labTests.firstOrNull() else labTest) } }
        if (q.metric == TrendMetric.LAB) {
            if (labTests.isEmpty()) Text(stringResource(R.string.no_verified_labs), color = MediNestTheme.scheme.onSurfaceVariant)
            else ChipRow(labTests, q.labTest, { it }) { t -> vm.update { copy(labTest = t) } }
        }
        ChipRow(RangePreset.entries, q.preset, {
            stringResource(when (it) { RangePreset.D7 -> R.string.r_7d; RangePreset.D30 -> R.string.r_30d; RangePreset.D90 -> R.string.r_90d; RangePreset.Y1 -> R.string.r_1y; RangePreset.ALL -> R.string.r_all; RangePreset.CUSTOM -> R.string.r_custom })
        }) { p -> vm.update { copy(preset = p) } }
        if (q.preset == RangePreset.CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            DateField(stringResource(R.string.from_date), q.customFrom, { v -> vm.update { copy(customFrom = v) } }, Modifier.weight(1f))
            DateField(stringResource(R.string.to_date), q.customTo, { v -> vm.update { copy(customTo = v) } }, Modifier.weight(1f))
        }
        ChipRow(Granularity.entries, q.granularity, {
            stringResource(when (it) { Granularity.RAW -> R.string.g_raw; Granularity.DAY -> R.string.g_daily; Granularity.WEEK -> R.string.g_weekly; Granularity.MONTH -> R.string.g_monthly })
        }) { g -> vm.update { copy(granularity = g) } }

        when (val r = result) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(r.message)
            is LoadState.Ready -> TrendBody(r.value, zone, q.granularity)
        }

        val ready = (result as? LoadState.Ready)?.value
        if (ready != null && (ready.series.any { it.points.isNotEmpty() } || !ready.counts.isNullOrEmpty())) {
            MediNestButton(stringResource(R.string.export_pdf), {
                val (from, to) = runCatching { vm.range(q) }.getOrDefault(null to null)
                TextDocumentPrinter.printBlocks(context, "MediNest trends ${patient?.displayId.orEmpty()}", exportBlocks(patient?.fullName, patient?.displayId, q.metric, q.labTest, from, to, zone, ready))
            }, kind = ButtonKind.Secondary)
        }

        SectionHeading(stringResource(R.string.medication_history))
        if (meds.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant) else MedicationTimeline(meds)
    }
}

@Composable
private fun TrendBody(r: TrendResult, zone: ZoneId, g: Granularity) {
    val counts = r.counts
    if (counts != null) {
        if (counts.isEmpty() || counts.all { it.count == 0 }) EmptyState(stringResource(R.string.no_data_range), "") else NeuCard(Modifier.fillMaxWidth()) {
            BarChart(counts, if (g == Granularity.MONTH) MONTH else DAY_SHORT)
            Text(stringResource(R.string.total_n, counts.sumOf { it.count }), style = MediNestTheme.typography.labelMedium)
        }
        return
    }
    if (r.series.all { it.points.isEmpty() }) { EmptyState(stringResource(R.string.no_data_range), ""); return }
    NeuCard(Modifier.fillMaxWidth()) {
        LineChart(r.series, zone, bandLow = r.band?.low, bandHigh = r.band?.high)
        r.band?.let { Text("${it.note}: ${it.low?.let(::fmtNum) ?: "—"}–${it.high?.let(::fmtNum) ?: "—"}", style = MediNestTheme.typography.labelSmall) }
        Text(stringResource(R.string.data_source, r.series.joinToString { it.source }.let { s -> s.split(", ").distinct().joinToString(", ") }), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
    r.series.forEach { s ->
        val st = Analytics.stats(s.points) ?: return@forEach
        SectionHeading("${s.name} (${s.unit})")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(stringResource(R.string.latest), fmtNum(st.last.value), Icons.Filled.Favorite, MediNestTheme.colors.iconChipGreen, Modifier.weight(1f))
            StatCard(stringResource(R.string.average), fmtNum(st.mean), Icons.Filled.Favorite, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
        }
        Text(
            stringResource(R.string.stats_line, st.count, fmtNum(st.min), fmtNum(st.max), (if (st.change > 0) "+" else "") + fmtNum(st.change), DATE.withZone(zone).format(st.first.at)),
            style = MediNestTheme.typography.bodySmall,
        )
    }
    Text(stringResource(R.string.analytics_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
}

/** Horizontal bars from start to stop (or today) for each medicine on the patient's list. */
@Composable
private fun MedicationTimeline(meds: List<MedicationSpan>) {
    val today = LocalDate.now()
    val start = meds.mapNotNull { it.start }.minOrNull() ?: today
    val total = ChronoUnit.DAYS.between(start, today).coerceAtLeast(1)
    meds.forEach { m ->
        val s = m.start ?: start
        val e = m.end ?: today
        val offset = ChronoUnit.DAYS.between(start, s).toFloat() / total
        val len = (ChronoUnit.DAYS.between(s, e).toFloat() / total).coerceAtLeast(0.02f)
        Column {
            Text("${m.name} · ${m.start?.format(DATE) ?: "?"} → ${m.end?.format(DATE) ?: if (m.active) stringResource(R.string.ongoing) else "?"}", style = MediNestTheme.typography.bodySmall)
            Box(Modifier.fillMaxWidth().height(10.dp).background(MediNestTheme.scheme.surfaceVariant, MediNestTheme.shapes.extraSmall)) {
                Row(Modifier.fillMaxWidth()) {
                    if (offset > 0f) Box(Modifier.weight(offset).fillMaxHeight())
                    Box(Modifier.weight(len.coerceAtMost(1f - offset).coerceAtLeast(0.01f)).fillMaxHeight().background(if (m.active) MediNestTheme.colors.heroEnd else MediNestTheme.scheme.outline, MediNestTheme.shapes.extraSmall))
                    val rest = 1f - offset - len
                    if (rest > 0.001f) Box(Modifier.weight(rest).fillMaxHeight())
                }
            }
        }
    }
}

private fun exportBlocks(
    name: String?, id: String?, metric: TrendMetric, lab: String?, from: java.time.Instant?, to: java.time.Instant?, zone: ZoneId, r: TrendResult,
): List<PrintBlock> = buildList {
    val f = DATE.withZone(zone)
    add(PrintBlock.Text("Patient trends", 2))
    add(PrintBlock.Text("${name.orEmpty()} · ${id.orEmpty()}", 1))
    add(PrintBlock.Text("${metric.label}${lab?.takeIf { metric == TrendMetric.LAB }?.let { ": $it" } ?: ""} · ${from?.let(f::format) ?: "all records"} – ${to?.minusSeconds(1)?.let(f::format) ?: "today"}", 0))
    r.counts?.let { c ->
        add(PrintBlock.Text("Counts per period", 1))
        c.filter { it.count > 0 }.forEach { add(PrintBlock.Text("${it.start}: ${it.count}", 0)) }
    }
    r.series.filter { it.points.isNotEmpty() }.let { list ->
        if (list.isNotEmpty()) add(PrintBlock.Chart(metric.label, list.first().unit, list.map { s -> s.name to s.points.map { it.at.toEpochMilli() to it.value } }, r.band?.low, r.band?.high))
        list.forEach { s ->
            val st = Analytics.stats(s.points) ?: return@forEach
            add(PrintBlock.Text("${s.name} (${s.unit}) — source: ${s.source}", 1))
            add(PrintBlock.Text("n=${st.count} · min ${fmtNum(st.min)} · max ${fmtNum(st.max)} · mean ${fmtNum(st.mean)} · change ${fmtNum(st.change)}", 0))
            s.points.forEach { p -> add(PrintBlock.Text("${DateTimeFormatter.ofPattern("d MMM yyyy HH:mm").withZone(zone).format(p.at)}   ${fmtNum(p.value)} ${s.unit}${p.label?.let { " ($it)" } ?: ""}", 3)) }
        }
    }
    r.band?.let { add(PrintBlock.Text("${it.note}: ${it.low?.let(::fmtNum) ?: "—"}–${it.high?.let(::fmtNum) ?: "—"}", 3)) }
    add(PrintBlock.Text("All values are recorded measurements; statistics are calculated by MediNest from those records. No values are estimated.", 3))
}

@Composable
fun ClinicAnalyticsScreen(vm: ClinicAnalyticsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        com.medinest.professional.core.designsystem.component.PageHero(stringResource(R.string.nav_analytics), Icons.Filled.Info, subtitle = stringResource(R.string.analytics_hero_sub), tone = com.medinest.professional.core.designsystem.component.HeroTones.Violet)
        when (val s = state) {
            LoadState.Loading -> repeat(3) { SkeletonBlock() }
            is LoadState.Error -> ErrorState(s.message)
            is LoadState.Ready -> {
                val a = s.value
                if (a.scopedToOwnPatients) Text(stringResource(R.string.scoped_note), style = MediNestTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard(stringResource(R.string.stat_total_patients), a.sexCounts.values.sum().toString(), Icons.Filled.Person, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
                    StatCard(stringResource(R.string.new_12m), a.registrations.sumOf { it.count }.toString(), Icons.Filled.Add, MediNestTheme.colors.iconChipOrange, Modifier.weight(1f))
                }
                if (a.includesClinical) {
                    MonthlyCard(stringResource(R.string.visits_per_month), a.consultations)
                    MonthlyCard(stringResource(R.string.prescriptions_per_month), a.prescriptions)
                }
                MonthlyCard(stringResource(R.string.registrations_per_month), a.registrations)
                GlassPanel(Modifier.fillMaxWidth()) {
                    SectionHeading(stringResource(R.string.appointments_12m))
                    if (a.appointmentsByStatus.isEmpty()) Text(stringResource(R.string.none_recorded))
                    a.appointmentsByStatus.forEach { (k, v) -> Text("${k.lowercase().replace('_', ' ')}: $v", style = MediNestTheme.typography.bodyMedium) }
                }
                if (a.includesClinical) GlassPanel(Modifier.fillMaxWidth()) {
                    SectionHeading(stringResource(R.string.top_diagnoses))
                    if (a.topDiagnoses.isEmpty()) Text(stringResource(R.string.none_recorded))
                    a.topDiagnoses.forEach { (d, c) -> Text("$d — $c", style = MediNestTheme.typography.bodyMedium) }
                    Text(stringResource(R.string.dx_counts_note), style = MediNestTheme.typography.labelSmall)
                }
                GlassPanel(Modifier.fillMaxWidth()) {
                    SectionHeading(stringResource(R.string.age_distribution))
                    a.ageBands.forEach { (band, c) -> Row(verticalAlignment = Alignment.CenterVertically) { Text(band, Modifier.weight(0.25f)); Text("$c", Modifier.weight(0.75f)) } }
                    Text(a.sexCounts.entries.joinToString { "${it.key.name.lowercase()}: ${it.value}" }, style = MediNestTheme.typography.bodySmall)
                }
                MediNestButton(stringResource(R.string.export_pdf), { TextDocumentPrinter.printBlocks(context, "MediNest clinic analytics", clinicExport(a)) }, kind = ButtonKind.Secondary)
                MediNestButton(stringResource(R.string.refresh), { vm.refresh() }, kind = ButtonKind.Secondary)
            }
        }
    }
}

@Composable
private fun MonthlyCard(title: String, buckets: List<com.medinest.professional.core.model.CountBucket>) {
    NeuCard(Modifier.fillMaxWidth()) {
        SectionHeading(title)
        BarChart(buckets, MONTH)
        Text(stringResource(R.string.total_n, buckets.sumOf { it.count }), style = MediNestTheme.typography.labelMedium)
    }
}

private fun clinicExport(a: ClinicAnalytics): List<PrintBlock> = buildList {
    add(PrintBlock.Text("Clinic analytics — last 12 months", 2))
    if (a.scopedToOwnPatients) add(PrintBlock.Text("Limited to patients assigned to the signed-in doctor.", 3))
    fun section(t: String, b: List<com.medinest.professional.core.model.CountBucket>) {
        if (b.isEmpty()) return
        add(PrintBlock.Text("$t (total ${b.sumOf { it.count }})", 1))
        add(PrintBlock.Text(b.joinToString("  ") { "${MONTH.format(it.start)}: ${it.count}" }, 0))
    }
    section("Consultations per month", a.consultations)
    section("Prescriptions issued per month", a.prescriptions)
    section("New patients per month", a.registrations)
    add(PrintBlock.Text("Appointments by status", 1))
    add(PrintBlock.Text(a.appointmentsByStatus.entries.joinToString { "${it.key.lowercase()}: ${it.value}" }.ifEmpty { "none" }, 0))
    if (a.topDiagnoses.isNotEmpty()) {
        add(PrintBlock.Text("Most recorded diagnoses (finalized consultations)", 1))
        a.topDiagnoses.forEach { add(PrintBlock.Text("${it.first}: ${it.second}", 0)) }
    }
    add(PrintBlock.Text("Age distribution", 1))
    add(PrintBlock.Text(a.ageBands.joinToString { "${it.first}: ${it.second}" }, 0))
    add(PrintBlock.Text("Counts are calculated by MediNest from stored records.", 3))
}

/** Set from the Home + menu: the Health tab opens the quick log as soon as it is shown. */
object QuickLogRequest { val open = kotlinx.coroutines.flow.MutableStateFlow(false) }

/** Family Health tab: pick a member, see how well they kept to their medicines, then their charts. */
@Composable
fun FamilyHealthScreen(vm: FamilyHealthViewModel = hiltViewModel(), trends: PatientTrendsViewModel = hiltViewModel()) {
    val members by vm.members.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val adherence by vm.adherence.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    androidx.compose.runtime.LaunchedEffect(members) {
        if (selected == null || members.none { it.id == selected }) members.firstOrNull()?.let { vm.select(it.id) }
    }
    androidx.compose.runtime.LaunchedEffect(selected) { selected?.let(trends::select) }
    val logResult by vm.logResult.collectAsStateWithLifecycle()
    // A saved quick log shows up in the chart straight away.
    androidx.compose.runtime.LaunchedEffect(logResult) { if (logResult == "") trends.refresh() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        SectionHeading(stringResource(R.string.health_title))
        if (members.isEmpty()) {
            EmptyState(stringResource(R.string.health_empty_title), stringResource(R.string.health_empty_body))
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            members.forEach { m -> FilterChip(selected == m.id, { vm.select(m.id) }, { Text(m.fullName.substringBefore(' ')) }) }
        }
        adherence?.let { a ->
            GlassPanel {
                Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                    Text(stringResource(R.string.health_adherence_title), style = MediNestTheme.clinicalType.sectionHeading)
                    if (a.totalDue == 0) Text(stringResource(R.string.health_adherence_none))
                    else {
                        Text(stringResource(R.string.health_adherence_pct, a.adherencePercent?.let { fmtNum(it) } ?: "–"), style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.health_adherence_detail, a.taken, a.totalDue, a.skipped, a.missed))
                    }
                }
            }
        }
        var logOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
        val requested by QuickLogRequest.open.collectAsStateWithLifecycle()
        androidx.compose.runtime.LaunchedEffect(requested, selected) {
            if (requested && selected != null) { QuickLogRequest.open.value = false; vm.clearLog(); logOpen = true }
        }
        if (selected != null) MediNestButton(stringResource(R.string.quick_log), { vm.clearLog(); logOpen = true }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, icon = Icons.Filled.Add)
        if (logOpen) QuickLogDialog(vm) { logOpen = false }
        if (selected != null) HealthConnectButton(vm)
        if (selected != null) PatientTrendsContent(embedded = true, vm = trends)
    }
}

/** Log a reading or a symptom in a few taps; the chart below picks it up straight away. */
@Composable
private fun QuickLogDialog(vm: FamilyHealthViewModel, close: () -> Unit) {
    val result by vm.logResult.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(result) { if (result == "") close() }
    var symptom by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var type by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(com.medinest.professional.core.model.VitalType.BLOOD_PRESSURE) }
    // Blood sugar is kept with the diabetes readings, not vital signs: null = a vital sign is chosen.
    var sugar by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
    var v1 by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    var v2 by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    var name by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    var severity by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(3f) }
    val sp = MediNestTheme.spacing
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.quick_log)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    FilterChip(!symptom, { symptom = false }, { Text(stringResource(R.string.quick_log_reading)) })
                    FilterChip(symptom, { symptom = true }, { Text(stringResource(R.string.quick_log_symptom)) })
                }
                if (!symptom) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                        listOf(
                            com.medinest.professional.core.model.VitalType.BLOOD_PRESSURE, com.medinest.professional.core.model.VitalType.HEART_RATE,
                            com.medinest.professional.core.model.VitalType.TEMPERATURE, com.medinest.professional.core.model.VitalType.WEIGHT,
                            com.medinest.professional.core.model.VitalType.OXYGEN_SATURATION,
                        ).forEach { t -> FilterChip(sugar == null && type == t, { type = t; sugar = null }, { Text(t.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }) }) }
                        FilterChip(sugar == true, { sugar = true }, { Text(stringResource(R.string.quick_log_sugar_fasting)) })
                        FilterChip(sugar == false, { sugar = false }, { Text(stringResource(R.string.quick_log_sugar_meal)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        FormField("${stringResource(R.string.quick_log_value)} (${if (sugar != null) "mg/dL" else type.unit})", v1, { v1 = it }, Modifier.weight(1f), keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                        if (sugar == null && type.hasSecondValue) FormField(stringResource(R.string.quick_log_lower), v2, { v2 = it }, Modifier.weight(1f), keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
                    }
                } else {
                    FormField(stringResource(R.string.quick_log_symptom_name), name, { name = it })
                    Text(stringResource(R.string.quick_log_severity, severity.toInt()))
                    androidx.compose.material3.Slider(severity, { severity = it }, valueRange = 1f..10f, steps = 8)
                }
                result?.takeIf { it.isNotEmpty() }?.let { Text(it, color = MediNestTheme.colors.critical) }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                when {
                    symptom -> vm.logSymptom(name, severity.toInt())
                    sugar != null -> vm.logGlucose(v1, sugar == true)
                    else -> vm.logReading(type, v1, v2)
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Import readings from Health Connect into the selected member, asking for access the first time. */
@Composable
private fun HealthConnectButton(vm: FamilyHealthViewModel) {
    val busy by vm.hcBusy.collectAsStateWithLifecycle()
    val msg by vm.hcMessage.collectAsStateWithLifecycle()
    val res = LocalContext.current.resources
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun runImport() = vm.importHealthConnect { n ->
        vm.hcSay(if (n == null) res.getString(R.string.hc_not_supported) else res.getQuantityString(R.plurals.hc_done, n, n))
    }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.health.connect.client.PermissionController.createRequestPermissionResultContract(),
    ) { granted -> if (granted.isEmpty()) vm.hcSay(res.getString(R.string.hc_none_granted)) else runImport() }
    MediNestButton(stringResource(if (busy) R.string.hc_importing else R.string.hc_import), {
        if (busy) return@MediNestButton
        when (vm.healthConnect.availability()) {
            com.medinest.professional.feature.health.HealthConnectImporter.Availability.NOT_SUPPORTED -> vm.hcSay(res.getString(R.string.hc_not_supported))
            com.medinest.professional.feature.health.HealthConnectImporter.Availability.NEEDS_INSTALL -> vm.hcSay(res.getString(R.string.hc_install))
            com.medinest.professional.feature.health.HealthConnectImporter.Availability.AVAILABLE -> scope.launch {
                val has = runCatching { vm.healthConnect.granted() }.getOrDefault(emptySet()).intersect(vm.healthConnect.permissions)
                if (has.isEmpty()) ask.launch(vm.healthConnect.permissions) else runImport()
            }
        }
    }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, enabled = !busy)
    msg?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
}
