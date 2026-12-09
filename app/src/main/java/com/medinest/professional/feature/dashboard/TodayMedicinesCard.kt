package com.medinest.professional.feature.dashboard

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.ActivityRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.PatientFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodayDose(val patientId: String, val name: String, val slot: DoseSlot)

@HiltViewModel
class TodayMedicinesViewModel @Inject constructor(
    patients: PatientRepository,
    private val activity: ActivityRepository,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val doses: StateFlow<List<TodayDose>> = patients.observeDirectory(PatientFilter())
        .catch { emit(emptyList()) }
        .flatMapLatest { list ->
            if (list.isEmpty()) flowOf(emptyList())
            else combine(list.take(MAX_MEMBERS).map { s ->
                activity.today(s.patient.id).catch { emit(emptyList()) }
                    .map { slots -> slots.map { TodayDose(s.patient.id, s.patient.fullName.substringBefore(' '), it) } }
            }) { all -> all.flatMap { it }.sortedBy { it.slot.at } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Active medicines with a dose count or schedule but no reminder: shown as a prompt to set one up. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val withoutReminders: StateFlow<Int> = patients.observeDirectory(PatientFilter())
        .catch { emit(emptyList()) }
        .flatMapLatest { list ->
            if (list.isEmpty()) flowOf(0)
            else combine(list.take(MAX_MEMBERS).map { s -> activity.medicinesWithoutReminder(s.patient.id).catch { emit(0) } }) { it.sum() }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun mark(d: TodayDose, outcome: DoseOutcome) {
        viewModelScope.launch {
            _message.value = runCatching { activity.recordDoseOutcome(d.slot, d.patientId, outcome, EntrySource.CAREGIVER) }
                .exceptionOrNull()?.message
        }
    }

    private companion object { const val MAX_MEMBERS = 12 }
}

/** Today's medicines for everyone: mark each dose taken, snoozed or skipped without opening the member. */
@Composable
fun TodayMedicinesCard(vm: TodayMedicinesViewModel = hiltViewModel(), openFamily: () -> Unit = {}) {
    val doses by vm.doses.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val missing by vm.withoutReminders.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    if (doses.isEmpty()) {
        // Medicines added but no reminders yet: say how to start, instead of showing nothing.
        if (missing > 0) GlassPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.today_meds_setup_title), style = MediNestTheme.clinicalType.sectionHeading)
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.today_meds_setup_body, missing, missing), style = MaterialTheme.typography.bodySmall)
            TextButton(openFamily) { Text(stringResource(R.string.today_meds_setup_action)) }
        }
        return
    }
    val time = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault())
    // Re-evaluated every minute, so Snooze appears when a dose becomes due while Home stays open.
    val now by androidx.compose.runtime.produceState(Instant.now()) {
        while (true) { kotlinx.coroutines.delay(60_000); value = Instant.now() }
    }
    val done = doses.count { it.slot.parsedOutcome == DoseOutcome.TAKEN || it.slot.parsedOutcome == DoseOutcome.SKIPPED }
    val multi = doses.map { it.patientId }.distinct().size > 1
    GlassPanel(Modifier.fillMaxWidth().animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
            Text(stringResource(R.string.today_meds_title, done, doses.size), style = MediNestTheme.clinicalType.sectionHeading)
            doses.forEach { d ->
                val outcome = d.slot.parsedOutcome
                val open = outcome == null || outcome == DoseOutcome.SNOOZED
                val due = !d.slot.at.isAfter(now.plusSeconds(3600))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (multi) "${d.name}: " else "") + d.slot.medicine, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val status = when (outcome) {
                            DoseOutcome.TAKEN -> stringResource(R.string.dose_action_taken)
                            DoseOutcome.SKIPPED -> stringResource(R.string.today_meds_skipped)
                            DoseOutcome.SNOOZED -> stringResource(R.string.today_meds_snoozed)
                            null -> null
                        }
                        Text(
                            time.format(d.slot.at) + (status?.let { ", $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Any of today's open doses can be marked taken or skipped early; snooze only once it is due.
                    if (open) {
                        TextButton({ vm.mark(d, DoseOutcome.TAKEN) }) { Text(stringResource(R.string.dose_action_taken)) }
                        if (outcome == null && due) TextButton({ vm.mark(d, DoseOutcome.SNOOZED) }) { Text(stringResource(R.string.dose_action_snooze)) }
                        TextButton({ vm.mark(d, DoseOutcome.SKIPPED) }) { Text(stringResource(R.string.dose_action_skip)) }
                    }
                }
            }
            message?.let { Text(it, color = MediNestTheme.colors.critical, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
