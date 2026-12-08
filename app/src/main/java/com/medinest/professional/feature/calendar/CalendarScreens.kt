package com.medinest.professional.feature.calendar

import androidx.compose.foundation.layout.height
import androidx.compose.animation.togetherWith
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.component.glass
import com.medinest.professional.core.designsystem.component.TimeField
import com.medinest.professional.core.designsystem.component.DateField
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Appointment
import com.medinest.professional.core.model.AppointmentStatus
import com.medinest.professional.core.model.AppointmentType
import com.medinest.professional.core.model.CalendarMath
import com.medinest.professional.core.model.CalendarView
import com.medinest.professional.feature.patients.LoadState
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
private val MONTH_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")

@Composable
fun statusChip(s: AppointmentStatus) = when (s) {
    AppointmentStatus.SCHEDULED -> StatusChip(stringResource(R.string.appt_scheduled), ClinicalStatus.Info)
    AppointmentStatus.COMPLETED -> StatusChip(stringResource(R.string.completed), ClinicalStatus.Healthy)
    AppointmentStatus.CANCELLED -> StatusChip(stringResource(R.string.status_cancelled), ClinicalStatus.Critical)
    AppointmentStatus.NO_SHOW -> StatusChip(stringResource(R.string.no_show), ClinicalStatus.FollowUp)
}

@Composable
fun AppointmentCard(a: Appointment, zone: ZoneId, showDate: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    NeuCard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Brand gradient time rail: scheduled visits glow, past or cancelled ones fade.
            Box(
                Modifier.padding(end = 10.dp).width(4.dp).height(40.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            com.medinest.professional.core.designsystem.theme.BrandGradients.Primary.map { it.copy(alpha = if (a.status == AppointmentStatus.SCHEDULED) 1f else 0.3f) },
                        ),
                        androidx.compose.foundation.shape.CircleShape,
                    ),
            )
            Column(Modifier.width(64.dp)) {
                Text(HM.withZone(zone).format(a.start), style = MediNestTheme.clinicalType.medicalUnit.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                Text(HM.withZone(zone).format(a.end), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f)) {
                Text(a.patientName ?: a.title, style = MediNestTheme.typography.titleSmall)
                Text(
                    listOfNotNull(
                        if (showDate) DAY_TITLE.withZone(zone).format(a.start) else null,
                        a.type.label.takeIf { a.patientName != null }?.let { if (a.title != it) "$it · ${a.title}" else it },
                        a.practitionerName,
                    ).joinToString(" · "),
                    style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant,
                )
            }
            statusChip(a.status)
        }
    }
}

@Composable
fun CalendarScreen(openAppointment: (String) -> Unit, newAppointment: (LocalDate) -> Unit, vm: CalendarViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val zone by vm.zone.collectAsStateWithLifecycle()
    val list by vm.appointments.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33 && vm.canManage) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        val todayDate = java.time.ZonedDateTime.now(zone).toLocalDate()
        com.medinest.professional.core.designsystem.component.PageHero(
            stringResource(R.string.nav_calendar), Icons.Filled.DateRange,
            subtitle = todayDate.format(DAY_TITLE), tone = com.medinest.professional.core.designsystem.component.HeroTones.Ocean,
            trailing = if (vm.canManage) { { com.medinest.professional.core.designsystem.component.HeroButton(stringResource(R.string.book), { newAppointment(st.anchor) }, Icons.Filled.Add) } } else null,
        )
        com.medinest.professional.core.designsystem.component.DateStrip(st.anchor, todayDate, { vm.openDay(it) })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
            CalendarView.entries.forEach { v ->
                FilterChip(st.view == v, { vm.setView(v) }, {
                    Text(stringResource(when (v) { CalendarView.DAY -> R.string.view_day; CalendarView.WEEK -> R.string.view_week; CalendarView.MONTH -> R.string.view_month; CalendarView.AGENDA -> R.string.view_agenda }))
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.move(false) }) { Text("‹") }
            val reducedMotion = MediNestTheme.reducedMotion
            androidx.compose.animation.AnimatedContent(
                targetState = st.anchor to st.view,
                transitionSpec = {
                    val dir = if (targetState.first >= initialState.first) 1 else -1
                    if (reducedMotion) androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(0))
                    else (androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(220)) { it / 3 * dir } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220))) togetherWith
                        (androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(180)) { -it / 3 * dir } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)))
                },
                modifier = Modifier.weight(1f),
                label = "period",
            ) { (anchor, view) ->
                Text(
                    when (view) {
                        CalendarView.MONTH -> anchor.format(MONTH_TITLE)
                        CalendarView.WEEK -> stringResource(R.string.week_of, anchor.format(DAY_TITLE))
                        else -> anchor.format(DAY_TITLE)
                    },
                    style = MediNestTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
            }
            TextButton(onClick = { vm.move(true) }) { Text("›") }
            TextButton(onClick = vm::today) { Text(stringResource(R.string.today)) }
        }
        if (zone.id != ZoneId.systemDefault().id) Text(stringResource(R.string.times_in_zone, zone.id), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)

        when (val l = list) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(l.message)
            is LoadState.Ready -> when (st.view) {
                CalendarView.DAY -> if (l.value.isEmpty()) EmptyState(stringResource(R.string.no_appointments_day), "")
                else l.value.forEachIndexed { i, it -> AppointmentCard(it, zone, false, Modifier.staggeredEnter(i)) { openAppointment(it.id) } }
                CalendarView.WEEK -> {
                    val (from, _) = CalendarMath.range(CalendarView.WEEK, st.anchor, zone)
                    val first = from.atZone(zone).toLocalDate()
                    (0L..6L).map { first.plusDays(it) }.forEach { day ->
                        val items = l.value.filter { it.start.atZone(zone).toLocalDate() == day }
                        Text(day.format(DAY_TITLE), style = MediNestTheme.typography.labelLarge, modifier = Modifier.clickable { vm.openDay(day) })
                        if (items.isEmpty()) Text("—", color = MediNestTheme.scheme.onSurfaceVariant)
                        items.forEach { AppointmentCard(it, zone, false) { openAppointment(it.id) } }
                    }
                }
                CalendarView.MONTH -> MonthGrid(st.anchor, zone, l.value, vm::openDay)
                CalendarView.AGENDA -> if (l.value.isEmpty()) EmptyState(stringResource(R.string.no_upcoming), "")
                else l.value.groupBy { it.start.atZone(zone).toLocalDate() }.forEach { (day, items) ->
                    SectionHeading(day.format(DAY_TITLE))
                    items.forEachIndexed { i, it -> AppointmentCard(it, zone, false, Modifier.staggeredEnter(i)) { openAppointment(it.id) } }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(anchor: LocalDate, zone: ZoneId, items: List<Appointment>, onDay: (LocalDate) -> Unit) {
    val first = anchor.withDayOfMonth(1)
    val lead = (first.dayOfWeek.value - 1)
    val days = first.lengthOfMonth()
    val counts = items.filter { it.status == AppointmentStatus.SCHEDULED }.groupingBy { it.start.atZone(zone).toLocalDate() }.eachCount()
    val today = LocalDate.now(zone)
    Row {
        java.time.DayOfWeek.entries.forEach { d ->
            Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault()), Modifier.weight(1f), textAlign = TextAlign.Center, style = MediNestTheme.typography.labelSmall)
        }
    }
    (0 until ((lead + days + 6) / 7)).forEach { week ->
        Row {
            (0 until 7).forEach { col ->
                val n = week * 7 + col - lead + 1
                Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                    if (n in 1..days) {
                        val date = first.withDayOfMonth(n)
                        val c = counts[date] ?: 0
                        val isToday = date == today
                        Column(
                            Modifier.fillMaxSize()
                                .then(
                                    if (isToday) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Primary), MediNestTheme.shapes.small)
                                    else Modifier.glass(MediNestTheme.shapes.small),
                                )
                                .clickable { onDay(date) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Text("$n", style = MediNestTheme.typography.bodySmall, color = if (isToday) androidx.compose.ui.graphics.Color.White else MediNestTheme.scheme.onSurface)
                            if (c > 0) Text("•$c", style = MediNestTheme.typography.labelSmall, color = if (isToday) androidx.compose.ui.graphics.Color.White else MediNestTheme.scheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppointmentEditorScreen(onDone: () -> Unit, vm: AppointmentEditorViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val results by vm.patientResults.collectAsStateWithLifecycle()
    LaunchedEffect(st.done) { if (st.done) onDone() }
    var query by remember { mutableStateOf("") }
    var cancelling by remember { mutableStateOf(false) }
    val d = st.draft
    val a = st.appointment
    val editable = vm.canManage && (a == null || a.status == AppointmentStatus.SCHEDULED)
    fun err(f: String) = st.error?.takeIf { it.field == f }?.message
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Text(stringResource(if (st.id == null) R.string.book_appointment else R.string.appointment), style = MediNestTheme.clinicalType.pageTitle)
        a?.let { Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) { statusChip(it.status) }; it.cancelReason?.let { r -> Text(stringResource(R.string.cancel_reason_label, r)) } }
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                Text(stringResource(R.string.appt_type), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppointmentType.entries.forEach { t -> FilterChip(d.type == t, { if (editable) vm.edit { copy(type = t) } }, { Text(t.label) }) }
                }
                if (d.type.needsPatient) {
                    Text("${stringResource(R.string.patient)}: ${st.patientName ?: stringResource(R.string.none_selected)}", style = MediNestTheme.typography.titleSmall)
                    if (editable) {
                        FormField(stringResource(R.string.search_patients_hint), query, { query = it; vm.search(it) }, error = err("patient"))
                        results.take(6).forEach { p ->
                            Text("${p.patient.fullName} · ${p.patient.displayId}", Modifier.fillMaxWidth().clickable { vm.pickPatient(p); query = "" }.padding(vertical = 8.dp))
                        }
                    }
                }
                FormField(stringResource(R.string.appt_title), d.title, { v -> vm.edit { copy(title = v) } }, error = err("title"), enabled = editable)
                if (st.doctors.isNotEmpty()) {
                    Text(stringResource(R.string.practitioner), style = MediNestTheme.clinicalType.fieldLabel)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(d.practitionerId == null, { if (editable) vm.edit { copy(practitionerId = null) } }, { Text(stringResource(R.string.unassigned)) })
                        st.doctors.forEach { doc -> FilterChip(d.practitionerId == doc.id, { if (editable) vm.edit { copy(practitionerId = doc.id) } }, { Text(doc.name) }) }
                    }
                }
                DateField(stringResource(R.string.appt_date), d.date.toString(), { v -> runCatching { LocalDate.parse(v) }.getOrNull()?.let { vm.edit { copy(date = it) } } }, enabled = editable)
                TimeField(stringResource(R.string.appt_time), d.startTime, { v -> vm.edit { copy(startTime = v) } }, error = err("startTime"), enabled = editable)
                if (st.id == null && editable) {
                    Text(stringResource(R.string.appt_repeat), style = MediNestTheme.clinicalType.fieldLabel)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        com.medinest.professional.core.model.AppointmentRecurrence.entries.forEach { rec ->
                            FilterChip(d.recurrence == rec, {
                                vm.edit { copy(recurrence = rec, recurrenceCount = if (rec == com.medinest.professional.core.model.AppointmentRecurrence.NONE) 1 else recurrenceCount.coerceAtLeast(4)) }
                            }, { Text(rec.label) })
                        }
                    }
                    if (d.recurrence != com.medinest.professional.core.model.AppointmentRecurrence.NONE) {
                        Text(stringResource(R.string.appt_repeat_count), style = MediNestTheme.clinicalType.fieldLabel)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(2, 4, 6, 8, 12).forEach { cnt ->
                                FilterChip(d.recurrenceCount == cnt, { vm.edit { copy(recurrenceCount = cnt) } }, { Text("$cnt×") })
                            }
                        }
                    }
                }
                a?.seriesId?.let {
                    StatusChip(stringResource(R.string.appt_series_badge, a.recurrenceRule.label), ClinicalStatus.Info)
                }
                Text(stringResource(R.string.duration_min), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(10, 15, 20, 30, 45, 60, 90).forEach { m -> FilterChip(d.durationMinutes == m, { if (editable) vm.edit { copy(durationMinutes = m) } }, { Text("$m") }) }
                }
                Text(stringResource(R.string.reminder), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf<Int?>(null, 15, 60, 1440).forEach { m ->
                        FilterChip(d.reminderMinutes == m, { if (editable) vm.edit { copy(reminderMinutes = m) } }, {
                            Text(when (m) { null -> stringResource(R.string.none); 1440 -> stringResource(R.string.one_day_before); else -> stringResource(R.string.min_before, m) })
                        })
                    }
                }
                FormField(stringResource(R.string.field_notes), d.notes, { v -> vm.edit { copy(notes = v) } }, singleLine = false, enabled = editable)
            }
        }
        st.error?.takeIf { it.field == null || it.field == "duration" || it.field == "reminder" || it.field == "status" || it.field == "reason" }?.let { ErrorState(it.message) }
        if (editable) MediNestButton(stringResource(if (st.saving) R.string.saving else R.string.save), { vm.save() }, Modifier.fillMaxWidth(), enabled = !st.saving)
        if (a != null && editable) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            MediNestButton(stringResource(R.string.mark_completed), { vm.setStatus(AppointmentStatus.COMPLETED, null) }, kind = ButtonKind.Secondary)
            MediNestButton(stringResource(R.string.no_show), { vm.setStatus(AppointmentStatus.NO_SHOW, null) }, kind = ButtonKind.Secondary)
            MediNestButton(stringResource(R.string.cancel), { cancelling = true }, kind = ButtonKind.Critical)
        }
    }
    if (st.conflicts.isNotEmpty()) GlassAlertDialog(
        onDismissRequest = vm::dismissConflicts,
        title = { Text(stringResource(R.string.double_booking)) },
        text = {
            Column {
                Text(stringResource(R.string.double_booking_body))
                st.conflicts.forEach { c -> Text("• ${HM.withZone(c.zone).format(c.start)}–${HM.withZone(c.zone).format(c.end)} ${c.patientName ?: c.title}") }
            }
        },
        confirmButton = { TextButton(onClick = { vm.save(allowOverlap = true) }) { Text(stringResource(R.string.book_anyway)) } },
        dismissButton = { TextButton(onClick = vm::dismissConflicts) { Text(stringResource(R.string.change_time)) } },
    )
    if (cancelling) {
        var reason by remember { mutableStateOf("") }
        var cancelEntireSeries by remember { mutableStateOf(false) }
        GlassAlertDialog(
            onDismissRequest = { cancelling = false },
            title = { Text(stringResource(R.string.cancel_appointment)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                    FormField(stringResource(R.string.reason), reason, { reason = it })
                    a?.seriesId?.let {
                        FilterChip(cancelEntireSeries, { cancelEntireSeries = !cancelEntireSeries }, { Text(stringResource(R.string.appt_cancel_series)) })
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = reason.isNotBlank(), onClick = {
                    val sid = a?.seriesId
                    if (cancelEntireSeries && sid != null) vm.cancelSeries(sid, reason)
                    else vm.setStatus(AppointmentStatus.CANCELLED, reason)
                    cancelling = false
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { cancelling = false }) { Text(stringResource(R.string.back)) } },
        )
    }
}

/** Patient profile tab listing the patient's appointments with a booking shortcut. */
@Composable
fun PatientAppointmentsTab(
    appointments: LoadState<List<Appointment>>,
    zone: ZoneId,
    canBook: Boolean,
    book: () -> Unit,
    open: (String) -> Unit,
) {
    if (canBook) MediNestButton(stringResource(R.string.book_appointment), book, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
    when (appointments) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(appointments.message)
        is LoadState.Ready -> if (appointments.value.isEmpty()) EmptyState(stringResource(R.string.no_appointments), "")
        else appointments.value.forEach { AppointmentCard(it, zone, true) { open(it.id) } }
    }
}
