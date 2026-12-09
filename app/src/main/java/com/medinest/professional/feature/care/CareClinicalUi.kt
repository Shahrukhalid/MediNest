package com.medinest.professional.feature.care

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.DateField
import com.medinest.professional.core.designsystem.component.DateTimeField
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FilterChip
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.IconBadge
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.RecordTimeline
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.CarePlanCategory
import com.medinest.professional.core.model.CarePlanStatus
import com.medinest.professional.core.model.CarePlanTaskStatus
import com.medinest.professional.core.model.CareStats
import com.medinest.professional.core.model.ConsentType
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.MaternalPhase
import com.medinest.professional.core.model.MoodLevel
import com.medinest.professional.core.model.TimelineCategory
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import com.medinest.professional.feature.pediatric.nowInput
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val DAY_FMT = DateTimeFormatter.ofPattern("d MMM yyyy")
private val TIMELINE_DAY = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val TIMELINE_TIME = DateTimeFormatter.ofPattern("HH:mm")

// ---------------- Maternal Health (Consent-Gated) ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaternalHealthSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val consented by vm.maternalConsent.collectAsStateWithLifecycle()
    val records by vm.maternal.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        if (!consented) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    IconBadge(Icons.Filled.Lock, MediNestTheme.colors.iconChipPurple)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.maternal_consent_title), style = MediNestTheme.typography.titleSmall)
                        Text(stringResource(R.string.maternal_consent_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
                if (vm.canWriteCare) {
                    MediNestButton(
                        stringResource(R.string.grant_maternal_consent),
                        { vm.setConsent(ConsentType.MATERNAL_HEALTH_TRACKING, true) },
                        Modifier.fillMaxWidth().padding(top = sp.sm),
                    )
                }
            }
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip("Consent active", ClinicalStatus.Healthy)
            if (vm.canWriteCare) {
                TextButton(onClick = { vm.setConsent(ConsentType.MATERNAL_HEALTH_TRACKING, false) }) {
                    Text(stringResource(R.string.revoke_consent))
                }
            }
        }

        if (consented) PregnancyCard(vm)
        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.log_maternal_record), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }

        when (val st = records) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { m ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val timing = when (m.phase) {
                                MaternalPhase.PREGNANCY -> m.gestationalWeeks?.let { "Week $it" + (m.gestationalDays?.let { d -> "+$d" } ?: "") }
                                MaternalPhase.POSTPARTUM -> m.postpartumDays?.let { "Day $it postpartum" }
                            }
                            Text("${m.phase.label}${timing?.let { " · $it" } ?: ""}", style = MediNestTheme.typography.titleSmall)
                            Text("${m.recordedDate.format(DAY_FMT)} · ${m.source.label}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            val details = listOfNotNull(
                                m.fundalHeightCm?.let { "Fundal height $it cm" },
                                m.fetalHeartRateBpm?.let { "FHR $it bpm" },
                                m.fetalMovements?.let { "Movements: $it" },
                                m.bleedingLevel?.let { "Bleeding: $it" },
                                m.bloodPressureNote?.let { "BP: $it" },
                                m.lactationStatus?.let { "Lactation: $it" },
                                m.incisionStatus?.let { "Incision: $it" },
                            ).joinToString(" · ")
                            if (details.isNotBlank()) Text(details, style = MediNestTheme.typography.bodySmall)
                            m.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                        }
                        if (vm.canWriteCare) TextButton(onClick = { vm.markInError("maternal", m.id) }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }

    if (adding) {
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var phase by remember { mutableStateOf(MaternalPhase.PREGNANCY) }
        var gw by remember { mutableStateOf("") }
        var gd by remember { mutableStateOf("") }
        var pp by remember { mutableStateOf("") }
        var fh by remember { mutableStateOf("") }
        var fhr by remember { mutableStateOf("") }
        var fm by remember { mutableStateOf("") }
        var bleed by remember { mutableStateOf("") }
        var bp by remember { mutableStateOf("") }
        var lact by remember { mutableStateOf("") }
        var inc by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CLINICIAN) }
        CareEntryDialog(stringResource(R.string.log_maternal_record), { adding = false }, {
            vm.addMaternal(date, phase, gw, gd, pp, fh, fhr, fm, bleed, bp, lact, inc, notes, source)
        }) {
            DateField(stringResource(R.string.measured_on), date, { date = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MaternalPhase.entries.forEach { p -> FilterChip(p == phase, { phase = p }, { Text(p.label) }) }
            }
            if (phase == MaternalPhase.PREGNANCY) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FormField("Gestational weeks", gw, { gw = it }, Modifier.weight(1f))
                    FormField("Days (0–6)", gd, { gd = it }, Modifier.weight(1f))
                }
                FormField("Fundal height (cm)", fh, { fh = it })
                FormField("Fetal heart rate (bpm)", fhr, { fhr = it })
                FormField("Fetal movements", fm, { fm = it })
            } else {
                FormField("Days postpartum", pp, { pp = it })
                FormField("Bleeding / lochia", bleed, { bleed = it })
                FormField("Lactation status", lact, { lact = it })
                FormField("Incision / healing", inc, { inc = it })
            }
            FormField("Blood pressure note", bp, { bp = it })
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}

// ---------------- Mental Wellness (Strict Consent + Privacy Controls) ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MentalWellnessSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val consented by vm.wellnessConsent.collectAsStateWithLifecycle()
    val logs by vm.wellness.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var revealPrivate by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        if (!consented) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    IconBadge(Icons.Filled.Lock, MediNestTheme.colors.iconChipPurple)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.wellness_consent_title), style = MediNestTheme.typography.titleSmall)
                        Text(stringResource(R.string.wellness_consent_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
                if (vm.canWriteCare) {
                    MediNestButton(
                        stringResource(R.string.grant_wellness_consent),
                        { vm.setConsent(ConsentType.MENTAL_WELLNESS_TRACKING, true) },
                        Modifier.fillMaxWidth().padding(top = sp.sm),
                    )
                }
            }
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
            StatusChip("Consent active", ClinicalStatus.Healthy)
            TextButton(onClick = { revealPrivate = !revealPrivate }) {
                Text(stringResource(if (revealPrivate) R.string.hide_private_notes else R.string.reveal_private_notes))
            }
            if (vm.canWriteCare) {
                TextButton(onClick = { vm.setConsent(ConsentType.MENTAL_WELLNESS_TRACKING, false) }) {
                    Text(stringResource(R.string.revoke_consent))
                }
            }
        }

        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.log_wellness_entry), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }

        when (val st = logs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { w ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Mood: ${w.moodLabel.label} (${w.moodScore}/5) · Stress: ${w.stressLevel}/5", style = MediNestTheme.typography.titleSmall)
                            Text("${DATE_TIME.format(w.at)} · ${w.source.label}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            if (w.isPrivate && !revealPrivate) {
                                Text(stringResource(R.string.private_entry_masked), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            } else {
                                w.triggers?.let { Text("Triggers: $it", style = MediNestTheme.typography.bodySmall) }
                                w.copingNotes?.let { Text("Coping: $it", style = MediNestTheme.typography.bodySmall) }
                                w.journalNote?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                            }
                        }
                        if (vm.canWriteCare) TextButton(onClick = { vm.markInError("mental_wellness", w.id) }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }

    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var mood by remember { mutableIntStateOf(3) }
        var stress by remember { mutableIntStateOf(2) }
        var sleepQ by remember { mutableStateOf("") }
        var triggers by remember { mutableStateOf("") }
        var coping by remember { mutableStateOf("") }
        var journal by remember { mutableStateOf("") }
        var isPrivate by remember { mutableStateOf(true) }
        var source by remember { mutableStateOf(EntrySource.PATIENT_REPORTED) }
        CareEntryDialog(stringResource(R.string.log_wellness_entry), { adding = false }, {
            vm.addWellness(at, mood, stress, sleepQ.trim().toIntOrNull(), triggers, coping, journal, isPrivate, source)
        }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            Text("Mood", style = MediNestTheme.typography.labelSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MoodLevel.entries.forEach { m -> FilterChip(m.score == mood, { mood = m.score }, { Text("${m.score} · ${m.label}") }) }
            }
            Text("Stress level (1–5)", style = MediNestTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..5).forEach { s -> FilterChip(s == stress, { stress = s }, { Text("$s") }) }
            }
            FormField("Sleep quality (1–5, optional)", sleepQ, { sleepQ = it })
            FormField("Triggers (optional)", triggers, { triggers = it })
            FormField("Coping strategies (optional)", coping, { coping = it })
            FormField("Journal note (optional)", journal, { journal = it }, singleLine = false)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(isPrivate, { isPrivate = it })
                Text(stringResource(R.string.keep_note_private))
            }
            SourceChips(source) { source = it }
        }
    }
}

// ---------------- Care Plans (Clinician Approval Required) ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarePlansSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val plans by vm.carePlans.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var addTaskPlanId by remember { mutableStateOf<String?>(null) }
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.care_plan_approval_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.new_care_plan), { creating = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }
        when (val st = plans) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { plan ->
                val (done, total) = CareStats.carePlanProgress(plan.tasks)
                GlassPanel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(plan.title, style = MediNestTheme.typography.titleMedium)
                            Text("${plan.category.label} · Authored by ${plan.authorName ?: "Staff"}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                        val chipStatus = when (plan.status) {
                            CarePlanStatus.APPROVED, CarePlanStatus.COMPLETED -> ClinicalStatus.Healthy
                            CarePlanStatus.DRAFT -> ClinicalStatus.FollowUp
                            CarePlanStatus.DISCONTINUED -> ClinicalStatus.Critical
                        }
                        StatusChip(
                            if (plan.status == CarePlanStatus.DRAFT) stringResource(R.string.pending_clinician_approval) else plan.status.label,
                            chipStatus,
                        )
                    }
                    Text(plan.goals, style = MediNestTheme.typography.bodyMedium, modifier = Modifier.padding(top = sp.xs))
                    plan.instructions?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                    val meta = listOfNotNull(
                        "Start: ${plan.startDate.format(DAY_FMT)}",
                        plan.followUpDate?.let { "Follow-up: ${it.format(DAY_FMT)}" },
                        plan.approverName?.let { "Approved by $it" },
                        if (total > 0) "Tasks: $done/$total" else null,
                    ).joinToString(" · ")
                    Text(meta, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

                    if (plan.tasks.isNotEmpty()) {
                        Column(Modifier.padding(top = sp.sm), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            plan.tasks.forEach { t ->
                                val completed = t.status == CarePlanTaskStatus.COMPLETED
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = completed,
                                        enabled = vm.canWriteCare && plan.status == CarePlanStatus.APPROVED,
                                        onCheckedChange = { checked ->
                                            vm.setTaskStatus(t.id, if (checked) CarePlanTaskStatus.COMPLETED else CarePlanTaskStatus.PENDING)
                                        },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(t.title, style = MediNestTheme.typography.bodyMedium)
                                        val tMeta = listOfNotNull(t.frequency, t.dueDate?.let { "Due ${it.format(DAY_FMT)}" }).joinToString(" · ")
                                        if (tMeta.isNotBlank()) Text(tMeta, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }

                    Row(Modifier.padding(top = sp.xs), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                        if (plan.status == CarePlanStatus.DRAFT && vm.canApproveCarePlan) {
                            MediNestButton(stringResource(R.string.approve_care_plan), { vm.approveCarePlan(plan.id) }, kind = ButtonKind.Primary)
                        }
                        if (vm.canWriteCare && (plan.status == CarePlanStatus.DRAFT || plan.status == CarePlanStatus.APPROVED)) {
                            TextButton(onClick = { addTaskPlanId = plan.id }) { Text(stringResource(R.string.add_task)) }
                        }
                        if (vm.canApproveCarePlan && plan.status == CarePlanStatus.APPROVED) {
                            TextButton(onClick = { vm.setCarePlanStatus(plan.id, CarePlanStatus.COMPLETED) }) { Text("Complete") }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        var title by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(CarePlanCategory.GENERAL) }
        var goals by remember { mutableStateOf("") }
        var instructions by remember { mutableStateOf("") }
        var startDate by remember { mutableStateOf(LocalDate.now().toString()) }
        var targetEnd by remember { mutableStateOf("") }
        var followUp by remember { mutableStateOf("") }
        var firstTask by remember { mutableStateOf("") }
        var approveNow by remember { mutableStateOf(vm.canApproveCarePlan) }
        CareEntryDialog(stringResource(R.string.new_care_plan), { creating = false }, {
            vm.createCarePlan(title, category, goals, instructions, startDate, targetEnd, followUp, firstTask, approveNow && vm.canApproveCarePlan)
        }) {
            FormField("Plan title", title, { title = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CarePlanCategory.entries.forEach { c -> FilterChip(c == category, { category = c }, { Text(c.label) }) }
            }
            FormField(stringResource(R.string.care_plan_goals), goals, { goals = it }, singleLine = false)
            FormField(stringResource(R.string.care_plan_instructions), instructions, { instructions = it }, singleLine = false)
            DateField("Start date", startDate, { startDate = it })
            DateField(stringResource(R.string.target_end_date_label), targetEnd, { targetEnd = it })
            DateField(stringResource(R.string.follow_up_date_label), followUp, { followUp = it })
            FormField("Initial care task (optional)", firstTask, { firstTask = it })
            if (vm.canApproveCarePlan) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(approveNow, { approveNow = it })
                    Text("Approve immediately")
                }
            }
        }
    }

    addTaskPlanId?.let { pid ->
        var title by remember { mutableStateOf("") }
        var freq by remember { mutableStateOf("") }
        var due by remember { mutableStateOf("") }
        CareEntryDialog(stringResource(R.string.add_task), { addTaskPlanId = null }, {
            vm.addCarePlanTask(pid, title, freq, due)
        }) {
            FormField("Task", title, { title = it })
            FormField("Frequency (optional)", freq, { freq = it })
            DateField("Due date (optional)", due, { due = it })
        }
    }
}

// ---------------- Unified Chronological Patient Timeline ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedTimelineSection(
    approvedAi: List<com.medinest.professional.core.model.AiAnalysis>,
    vm: CareExpansionViewModel = hiltViewModel(),
) {
    val items by vm.unifiedTimeline.collectAsStateWithLifecycle()
    val includeAudit by vm.includeAudit.collectAsStateWithLifecycle()
    var catFilter by rememberSaveable { mutableStateOf<TimelineCategory?>(null) }
    val zone = ZoneId.systemDefault()
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        if (approvedAi.isNotEmpty()) {
            SectionHeading(stringResource(R.string.ai_approved_summaries))
            approvedAi.forEach { a -> com.medinest.professional.feature.ai.AiAnalysisCard(a, canReview = false, onReview = {}) }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.include_audit_log), Modifier.weight(1f), style = MediNestTheme.typography.bodyMedium)
            Switch(includeAudit, vm::setIncludeAudit)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(catFilter == null, { catFilter = null }, { Text(stringResource(R.string.activity_all)) })
            TimelineCategory.entries.forEach { c ->
                FilterChip(catFilter == c, { catFilter = c }, { Text(c.label) })
            }
        }

        when (val st = items) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> {
                val filtered = st.value.filter { catFilter == null || it.category == catFilter }
                if (filtered.isEmpty()) {
                    EmptyState(stringResource(R.string.activity_empty_title), stringResource(R.string.activity_empty_body))
                } else {
                    var lastDay: LocalDate? = null
                    filtered.take(150).forEach { entry ->
                        val day = entry.at.atZone(zone).toLocalDate()
                        if (day != lastDay) {
                            Text(
                                TIMELINE_DAY.format(day),
                                style = MediNestTheme.typography.labelLarge,
                                color = MediNestTheme.scheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = sp.xs),
                            )
                            lastDay = day
                        }
                        val (icon, tint) = when (entry.category) {
                            TimelineCategory.CLINICAL -> Icons.Filled.Edit to MediNestTheme.colors.iconChipGreen
                            TimelineCategory.MEDICINES -> Icons.Filled.Favorite to MediNestTheme.colors.iconChipOrange
                            TimelineCategory.CARE -> Icons.Filled.CheckCircle to MediNestTheme.scheme.primary
                            TimelineCategory.RECORDS -> Icons.Filled.DateRange to MediNestTheme.colors.iconChipBlue
                            TimelineCategory.AUDIT -> Icons.Filled.Info to MediNestTheme.colors.iconChipPurple
                        }
                        NeuCard(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                                IconBadge(icon, tint)
                                Column(Modifier.weight(1f)) {
                                    Text(entry.kindLabel, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                                    Text(entry.title, style = MediNestTheme.typography.titleSmall)
                                    val sub = listOfNotNull(entry.detail, entry.sourceLabel).joinToString(" · ")
                                    if (sub.isNotBlank()) Text(sub, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                                }
                                Text(TIMELINE_TIME.format(entry.at.atZone(zone)), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Pregnancy at a glance: due date, week, trimester and the next antenatal check-up (WHO 2016 schedule). */
@Composable
private fun PregnancyCard(vm: CareExpansionViewModel) {
    val lmp by vm.lmp.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    var editing by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    val st = lmp?.let { com.medinest.professional.core.model.PregnancyGuide.status(it, LocalDate.now()) }
    com.medinest.professional.core.designsystem.component.GlassPanel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pregnancy_title), style = MediNestTheme.clinicalType.sectionHeading)
        if (st == null || editing) {
            Text(stringResource(R.string.pregnancy_lmp_hint), style = MediNestTheme.typography.bodySmall)
            DateField(stringResource(R.string.pregnancy_lmp), raw, { raw = it }, error = err)
            MediNestButton(stringResource(R.string.save), { err = vm.setLmp(raw); if (err == null) editing = false }, Modifier.fillMaxWidth())
        } else {
            Text(stringResource(R.string.pregnancy_week, st.weeks, st.days, st.trimester), style = MediNestTheme.typography.titleMedium)
            Text(stringResource(R.string.pregnancy_due, st.dueDate.format(DAY_FMT), maxOf(0L, st.daysToGo)))
            if (st.nextContactWeek != null && st.nextContactDate != null)
                Text(stringResource(R.string.pregnancy_next_contact, st.nextContactWeek, st.nextContactDate.format(DAY_FMT)))
            Text(stringResource(R.string.pregnancy_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                TextButton(onClick = { raw = lmp.toString(); editing = true }) { Text(stringResource(R.string.pregnancy_change)) }
                TextButton(onClick = { vm.clearLmp() }) { Text(stringResource(R.string.pregnancy_clear)) }
            }
        }
    }
}
