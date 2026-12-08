package com.medinest.professional.feature.reports

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.DailyReportRepository
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ClinicDailyReport
import com.medinest.professional.core.model.DailyReports
import com.medinest.professional.core.model.PatientDailyReport
import com.medinest.professional.core.print.PrintBlock
import com.medinest.professional.core.print.TextDocumentPrinter
import com.medinest.professional.feature.patients.ActivityRowCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

sealed interface ReportState {
    data object Loading : ReportState
    data class Patient(val r: PatientDailyReport) : ReportState
    data class Clinic(val r: ClinicDailyReport) : ReportState
    data class Error(val message: String) : ReportState
}

@HiltViewModel
class DailyReportViewModel @Inject constructor(private val repo: DailyReportRepository, savedState: SavedStateHandle) : ViewModel() {
    val patientId: String? = savedState.get<String>("patientId")?.takeIf { it.isNotBlank() }
    private val _day = MutableStateFlow(LocalDate.now())
    val day: StateFlow<LocalDate> = _day.asStateFlow()
    private val _state = MutableStateFlow<ReportState>(ReportState.Loading)
    val state: StateFlow<ReportState> = _state.asStateFlow()

    init { load() }

    fun shift(days: Long) { val d = _day.value.plusDays(days); if (!d.isAfter(LocalDate.now())) { _day.value = d; load() } }

    private fun load() = viewModelScope.launch {
        _state.value = ReportState.Loading
        _state.value = try {
            if (patientId != null) ReportState.Patient(repo.patient(patientId, _day.value)) else ReportState.Clinic(repo.clinic(_day.value))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { ReportState.Error(e.toFormError().message) }
    }

    /** Builds the PDF content (text plus 7-day vital charts for a patient) and hands it to the system print / Save as PDF dialog. */
    fun export(print: (String, List<PrintBlock>) -> Unit) = viewModelScope.launch {
        try {
            val by = repo.preparer()
            when (val s = _state.value) {
                is ReportState.Patient -> {
                    val blocks = DailyReports.lines(s.r, by).map { PrintBlock.Text(it.first, it.second) } +
                        repo.weekTrends(patientId!!, _day.value).map { t -> PrintBlock.Chart("${t.name}, last 7 days", t.unit, listOf(t.name to t.points.map { it.at.toEpochMilli() to it.value })) }
                    repo.exported(patientId); print("MediNest daily report ${s.r.day}", blocks)
                }
                is ReportState.Clinic -> { repo.exported(null); print("MediNest clinic report ${s.r.day}", DailyReports.lines(s.r, by).map { PrintBlock.Text(it.first, it.second) }) }
                else -> Unit
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = ReportState.Error(e.toFormError().message) }
    }
}

private val DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

/** Daily report for one patient (from the Activity tab) or for the clinic (from the dashboard menu). */
@Composable
fun DailyReportScreen(vm: DailyReportViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val day by vm.day.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        com.medinest.professional.core.designsystem.component.PageHero(stringResource(if (vm.patientId != null) R.string.daily_report_patient else R.string.daily_report_clinic), Icons.Filled.DateRange, subtitle = stringResource(R.string.reports_hero_sub), tone = com.medinest.professional.core.designsystem.component.HeroTones.Teal)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.shift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_day)) }
            val reduced = MediNestTheme.reducedMotion
            AnimatedContent(day, Modifier.weight(1f), transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                if (reduced) androidx.compose.animation.ContentTransform(fadeIn(androidx.compose.animation.core.tween(0)), fadeOut(androidx.compose.animation.core.tween(0)))
                else (slideInHorizontally { it / 3 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 * dir } + fadeOut())
            }, label = "day") { d -> Text(DAY.format(d), style = MediNestTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            IconButton(onClick = { vm.shift(1) }, enabled = day.isBefore(LocalDate.now())) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_day)) }
        }
        when (val s = st) {
            ReportState.Loading -> repeat(3) { SkeletonBlock() }
            is ReportState.Error -> ErrorState(s.message)
            is ReportState.Patient -> PatientReport(s.r)
            is ReportState.Clinic -> ClinicReport(s.r)
        }
        if (st is ReportState.Patient || st is ReportState.Clinic) MediNestButton(stringResource(R.string.export_pdf), {
            vm.export { name, blocks -> TextDocumentPrinter.printBlocks(ctx, name, blocks) }
        }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, icon = Icons.Filled.Share)
        Text(stringResource(R.string.daily_report_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
}

@Composable
private fun PatientReport(r: PatientDailyReport) {
    val c = MediNestTheme.colors
    val sp = MediNestTheme.spacing
    if (r.isEmpty) { EmptyState(stringResource(R.string.daily_report_empty_title), stringResource(R.string.daily_report_empty_body)); return }
    Row(Modifier.staggeredEnter(0), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        StatCard(stringResource(R.string.dose_given), r.doses.given.toString(), Icons.Filled.CheckCircle, c.success, Modifier.weight(1f))
        StatCard(stringResource(R.string.doses_missed), r.doses.missed.toString(), Icons.Filled.Warning, c.warning, Modifier.weight(1f))
        StatCard(stringResource(R.string.entries), r.items.size.toString(), Icons.Filled.List, c.iconChipBlue, Modifier.weight(1f))
    }
    if (r.feeds + r.nappies > 0 || r.sleepMinutes > 0) GlassPanel(Modifier.fillMaxWidth().staggeredEnter(1)) {
        SectionHeading(stringResource(R.string.activity_care))
        Text(stringResource(R.string.care_line, r.feeds, "%.0f".format(r.feedMl), r.sleepMinutes / 60, r.sleepMinutes % 60, r.nappies), style = MediNestTheme.typography.bodyMedium)
    }
    if (r.vitals.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth().staggeredEnter(2)) {
        SectionHeading(stringResource(R.string.tab_vitals))
        r.vitals.forEach { v ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(v.type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
                Text(DailyReports.vitalText(v), style = MediNestTheme.typography.titleSmall)
            }
        }
    }
    SectionHeading(stringResource(R.string.everything_recorded))
    val zone = ZoneId.systemDefault()
    r.items.forEachIndexed { i, it -> ActivityRowCard(it, zone, Modifier.staggeredEnter((i + 3).coerceAtMost(12))) }
}

@Composable
private fun ClinicReport(r: ClinicDailyReport) {
    val c = MediNestTheme.colors
    val sp = MediNestTheme.spacing
    Row(Modifier.staggeredEnter(0), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        StatCard(stringResource(R.string.appointments), r.appointmentTotal.toString(), Icons.Filled.DateRange, c.iconChipBlue, Modifier.weight(1f))
        StatCard(stringResource(R.string.new_patients), r.newPatients.toString(), Icons.Filled.Person, c.iconChipGreen, Modifier.weight(1f))
        StatCard(stringResource(R.string.kind_consult), r.consultations.toString(), Icons.Filled.Edit, c.iconChipOrange, Modifier.weight(1f))
    }
    GlassPanel(Modifier.fillMaxWidth().staggeredEnter(1)) {
        SectionHeading(stringResource(R.string.activity_reports))
        Text(stringResource(R.string.clinic_reports_line, r.labReports, r.documents, r.aiDrafts), style = MediNestTheme.typography.bodyMedium)
        if (r.appointments.isNotEmpty()) Text(r.appointments.entries.sortedBy { it.key }.joinToString(" · ") { "${it.key.lowercase()} ${it.value}" }, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
    GlassPanel(Modifier.fillMaxWidth().staggeredEnter(2)) {
        SectionHeading(stringResource(R.string.activity_medicines))
        Text(stringResource(R.string.doses_line, r.doses.given, r.doses.skipped, r.doses.missed, r.doses.pending), style = MediNestTheme.typography.bodyMedium)
    }
    if (r.busiest.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth().staggeredEnter(3)) {
        SectionHeading(stringResource(R.string.most_activity))
        val max = r.busiest.first().second.coerceAtLeast(1)
        r.busiest.forEachIndexed { i, (name, n) -> ActivityBar(name, n, n / max.toFloat(), i) }
    }
}

/** A labelled bar that grows to its share on a spring. */
@Composable
private fun ActivityBar(label: String, n: Int, share: Float, index: Int) {
    val reduced = MediNestTheme.reducedMotion
    val grow = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (reduced) share else 0f) }
    androidx.compose.runtime.LaunchedEffect(share) { if (!reduced) { kotlinx.coroutines.delay(60L * index); grow.animateTo(share, androidx.compose.animation.core.spring(0.7f, 140f)) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row { Text(label, Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium); Text(n.toString(), style = MediNestTheme.typography.titleSmall) }
        androidx.compose.foundation.layout.Box(
            Modifier.padding(top = 4.dp).fillMaxWidth(grow.value.coerceIn(0.02f, 1f)).height(8.dp)
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(MediNestTheme.scheme.primary.copy(alpha = 0.55f), MediNestTheme.scheme.primary)), androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
        )
    }
}

