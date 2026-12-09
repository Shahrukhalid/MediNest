package com.medinest.professional.feature.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import com.medinest.professional.core.designsystem.component.shimmerSweep
import com.medinest.professional.core.designsystem.component.pressScale
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import com.medinest.professional.core.designsystem.component.staggeredEnter
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.HeroCard
import com.medinest.professional.core.designsystem.component.QuickAction
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatCard
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import java.time.LocalTime

/** Navigation callbacks are routes owned by the app shell. */
data class DashboardActions(
    /** Hidden for an individual practitioner, who has no front desk or waiting room. */
    val showClinicQueue: Boolean = true,
    /** Personal & family workspace: family wording, no clinic statistics, reports or registration charts. */
    val family: Boolean = false,
    /** Opens the patient (or family) list for searching; distinct from adding a new person. */
    val searchPatients: () -> Unit = {},
    val openPatients: () -> Unit = {},
    val openCalendar: () -> Unit = {},
    val openConsultation: () -> Unit = {},
    val openAssistant: () -> Unit = {},
    val openPatient: (String) -> Unit = {},
    val openAiSettings: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val openClinicReport: () -> Unit = {},
    val openNearby: () -> Unit = {},
    val openClinicQueue: () -> Unit = {},
    val openChildCare: () -> Unit = {},
    val doctorName: String = "",
)

@Composable
fun DashboardScreen(actions: DashboardActions, viewModel: DashboardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val monthly by viewModel.monthlyRegistrations.collectAsStateWithLifecycle()
    val recent by viewModel.recentPatients.collectAsStateWithLifecycle()
    val activity by viewModel.latestActivity.collectAsStateWithLifecycle()
    val consults by viewModel.recentConsultations.collectAsStateWithLifecycle()
    val reports by viewModel.recentReports.collectAsStateWithLifecycle()
    DashboardContent(state, actions, monthly, recent, activity, consults, reports) {
        if (actions.family) TodayMedicinesCard(openFamily = actions.searchPatients)
    }
}

@Composable
internal fun DashboardContent(
    state: DashboardUiState,
    actions: DashboardActions,
    monthly: List<com.medinest.professional.core.model.CountBucket> = emptyList(),
    recent: List<com.medinest.professional.core.model.PatientSummary> = emptyList(),
    activity: List<com.medinest.professional.core.model.ActivityItem> = emptyList(),
    recentConsultations: List<com.medinest.professional.core.model.ActivityItem> = emptyList(),
    recentReports: List<com.medinest.professional.core.model.ActivityItem> = emptyList(),
    /** Personal and family use: today's medicines, shown under the search bar. */
    todayCard: @Composable () -> Unit = {},
) {
    val s = MediNestTheme.spacing
    val c = MediNestTheme.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.screenPadding),
        verticalArrangement = Arrangement.spacedBy(s.lg),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(greetingRes()), style = MediNestTheme.typography.titleMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                Text(actions.doctorName.ifBlank { stringResource(R.string.app_full_name) }, style = MediNestTheme.clinicalType.pageTitle)
            }
            var menuOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.IconButton(onClick = { menuOpen = true }) {
                    androidx.compose.material3.Icon(Icons.Filled.MoreVert, stringResource(R.string.menu_more_options))
                }
                com.medinest.professional.core.designsystem.component.GlassMenu(menuOpen, { menuOpen = false }, listOfNotNull(
                    com.medinest.professional.core.designsystem.component.GlassMenuItem(stringResource(R.string.menu_calendar), Icons.Filled.DateRange, actions.openCalendar),
                    // The clinic's daily report has no meaning for a family workspace.
                    if (actions.family) null else com.medinest.professional.core.designsystem.component.GlassMenuItem(stringResource(R.string.daily_report_clinic), Icons.Filled.List, actions.openClinicReport),
                    com.medinest.professional.core.designsystem.component.GlassMenuItem(stringResource(R.string.nearby_title), Icons.Filled.LocationOn, actions.openNearby),
                    com.medinest.professional.core.designsystem.component.GlassMenuItem(stringResource(R.string.menu_ai_settings), Icons.Filled.Star, actions.openAiSettings),
                    com.medinest.professional.core.designsystem.component.GlassMenuItem(stringResource(R.string.menu_settings), Icons.Filled.Settings, actions.openSettings),
                ))
            }
            com.medinest.professional.feature.patients.PatientAvatar(actions.doctorName.ifBlank { "M N" }, size = 52.dp)
        }

        com.medinest.professional.core.designsystem.component.GlassSearchBar(
            stringResource(if (actions.family) R.string.search_family_hint else R.string.search_patients_hint), actions.searchPatients, Modifier.staggeredEnter(0),
        )
        todayCard()

        val heroPress = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        HeroCard(
            Modifier.fillMaxWidth().staggeredEnter(1)
                .then(Modifier.pressScale(heroPress))
                .clip(MediNestTheme.shapes.large)
                .then(Modifier.shimmerSweep())
                .clickable(heroPress, androidx.compose.material3.ripple(), onClick = actions.openCalendar),
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.todays_appointments), style = MediNestTheme.typography.titleSmall, color = Color.White)
                    com.medinest.professional.core.designsystem.component.AnimatedCount(
                        (state as? DashboardUiState.Ready)?.todaysAppointments?.toString(), MediNestTheme.typography.displayMedium, color = Color.White,
                    )
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.size(52.dp).background(Color.White.copy(alpha = 0.18f), MediNestTheme.shapes.medium),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) { androidx.compose.material3.Icon(Icons.Filled.DateRange, null, tint = Color.White) }
            }
            androidx.compose.material3.TextButton(onClick = actions.openCalendar, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text(stringResource(R.string.view_schedule), color = Color.White, style = MediNestTheme.typography.labelLarge)
            }
        }

        when (state) {
            DashboardUiState.Loading -> repeat(2) { SkeletonBlock() }
            is DashboardUiState.Error -> ErrorState(state.message)
            is DashboardUiState.Ready -> {
                // A count that cannot be computed shows "—", never a made-up number.
                Row(Modifier.staggeredEnter(2), horizontalArrangement = Arrangement.spacedBy(s.sm)) {
                    StatCard(stringResource(if (actions.family) R.string.stat_family_members else R.string.stat_total_patients), state.totalPatients?.toString(), Icons.Filled.Person, c.iconChipBlue, Modifier.weight(1f))
                    StatCard(stringResource(R.string.stat_follow_ups), state.pendingFollowUps?.toString(), Icons.Filled.Refresh, c.iconChipOrange, Modifier.weight(1f))
                    if (!actions.family) StatCard(stringResource(R.string.stat_ai_drafts), state.aiDraftsToReview?.toString(), Icons.Filled.List, c.iconChipPurple, Modifier.weight(1f))
                }
                if (!actions.family) Text(stringResource(R.string.stat_new_patients_line, state.newPatients30d?.toString() ?: "—"), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }

        androidx.compose.foundation.layout.Box(Modifier.staggeredEnter(3)) { CopilotCard(actions.openAssistant, actions.openAiSettings) }

        if (activity.isNotEmpty()) {
            SectionHeading(stringResource(R.string.latest_activity))
            val zone = java.time.ZoneId.systemDefault()
            activity.forEachIndexed { i, a ->
                com.medinest.professional.feature.patients.ActivityRowCard(a, zone, Modifier.staggeredEnter(4 + i), showPatient = true, onClick = { actions.openPatient(a.patientId) })
            }
        }

        SectionHeading(stringResource(R.string.quick_actions))
        Row(Modifier.staggeredEnter(4 + activity.size), horizontalArrangement = Arrangement.spacedBy(s.sm)) {
            QuickAction(stringResource(if (actions.family) R.string.qa_add_member else R.string.qa_add_patient), Icons.Filled.Person, c.iconChipBlue, actions.openPatients, Modifier.weight(1f))
            QuickAction(stringResource(if (actions.family) R.string.qa_log_visit else R.string.qa_new_consult), Icons.Filled.Edit, c.iconChipGreen, actions.openConsultation, Modifier.weight(1f))
            if (actions.family) QuickAction(stringResource(R.string.qa_child_care), Icons.Filled.Favorite, c.iconChipOrange, actions.openChildCare, Modifier.weight(1f))
            if (actions.showClinicQueue) QuickAction(stringResource(R.string.qa_clinic_queue), Icons.Filled.List, c.iconChipOrange, actions.openClinicQueue, Modifier.weight(1f))
            QuickAction(stringResource(R.string.nav_assistant), Icons.Filled.Star, c.iconChipPurple, actions.openAssistant, Modifier.weight(1f))
        }

        if (!actions.family && monthly.any { it.count > 0 }) {
            SectionHeading(stringResource(R.string.dash_monthly_registrations))
            com.medinest.professional.core.designsystem.component.NeuCard(Modifier.fillMaxWidth()) {
                com.medinest.professional.core.designsystem.component.BarChart(monthly, java.time.format.DateTimeFormatter.ofPattern("MMM"), unitLabel = stringResource(R.string.patients_unit))
            }
        }
        if (recentConsultations.isNotEmpty()) {
            SectionHeading(stringResource(if (com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current) R.string.dash_recent_doctor_visits else R.string.dash_recent_consultations))
            val zone = java.time.ZoneId.systemDefault()
            recentConsultations.forEachIndexed { i, cItem ->
                com.medinest.professional.feature.patients.ActivityRowCard(cItem, zone, Modifier.staggeredEnter(6 + i), showPatient = true, onClick = { actions.openPatient(cItem.patientId) })
            }
        }
        if (recentReports.isNotEmpty()) {
            SectionHeading(stringResource(R.string.dash_recent_reports))
            val zone = java.time.ZoneId.systemDefault()
            recentReports.forEachIndexed { i, rItem ->
                com.medinest.professional.feature.patients.ActivityRowCard(rItem, zone, Modifier.staggeredEnter(6 + i), showPatient = true, onClick = { actions.openPatient(rItem.patientId) })
            }
        }
        if (recent.isNotEmpty()) {
            SectionHeading(stringResource(R.string.dash_recent_patients))
            recent.forEachIndexed { i, r ->
                com.medinest.professional.core.designsystem.component.NeuCard(Modifier.fillMaxWidth().staggeredEnter(6 + i), onClick = { actions.openPatient(r.patient.id) }) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(s.md)) {
                        com.medinest.professional.feature.patients.PatientAvatar(r.patient.fullName, size = 44.dp)
                        Column(Modifier.weight(1f)) {
                            Text(r.patient.fullName, style = MediNestTheme.typography.titleSmall, maxLines = 1)
                            Text(r.patient.displayId, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        com.medinest.professional.core.designsystem.component.TimeChip(
                            android.text.format.DateUtils.getRelativeTimeSpanString(
                                r.patient.registeredAt.toEpochMilli(), System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
                                android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE,
                            ).toString(),
                        )
                    }
                }
            }
        }
    }
}

private fun greetingRes(): Int = when (LocalTime.now().hour) {
    in 5..11 -> R.string.greeting_morning
    in 12..16 -> R.string.greeting_afternoon
    else -> R.string.greeting_evening
}
