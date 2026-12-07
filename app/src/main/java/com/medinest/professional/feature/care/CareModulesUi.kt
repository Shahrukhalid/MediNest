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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Slider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.DateTimeField
import com.medinest.professional.core.designsystem.component.EmptyState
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
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ActivityCategory
import com.medinest.professional.core.model.ActivityIntensity
import com.medinest.professional.core.model.CareStats
import com.medinest.professional.core.model.DietaryCategory
import com.medinest.professional.core.model.EntrySource
import com.medinest.professional.core.model.FluidType
import com.medinest.professional.core.model.MealType
import com.medinest.professional.core.model.SymptomSeverity
import com.medinest.professional.core.model.SymptomStatus
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import com.medinest.professional.feature.pediatric.nowInput
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.roundToInt

@Composable
internal fun CareEntryDialog(
    title: String,
    onDismiss: () -> Unit,
    submit: suspend () -> FormError?,
    content: @Composable () -> Unit,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content()
                error?.let { Text(it, color = MediNestTheme.scheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val e = submit()
                    saving = false
                    if (e == null) onDismiss() else error = e.message
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceChips(selected: EntrySource, onSelect: (EntrySource) -> Unit) {
    Text(stringResource(R.string.entry_source_label), style = MediNestTheme.typography.labelSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        EntrySource.entries.forEach { s -> FilterChip(s == selected, { onSelect(s) }, { Text(s.label) }) }
    }
}

// ---------------- Nutrition & Dietary Restrictions ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NutritionSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val logs by vm.nutrition.collectAsStateWithLifecycle()
    val restrictions by vm.restrictions.collectAsStateWithLifecycle()
    var addMeal by remember { mutableStateOf(false) }
    var addRestriction by remember { mutableStateOf(false) }
    val list = (logs as? LoadState.Ready)?.value.orEmpty()
    val summary = CareStats.nutrition24h(list, Instant.now())
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatCard(stringResource(R.string.meals_24h), summary.mealCount.toString(), Icons.Filled.Favorite, MediNestTheme.colors.iconChipGreen, Modifier.weight(1f))
            StatCard(stringResource(R.string.calories_24h), if (summary.totalCaloriesKcal > 0) "${summary.totalCaloriesKcal} kcal" else "—", Icons.Filled.Favorite, MediNestTheme.colors.iconChipOrange, Modifier.weight(1f))
        }

        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeading(stringResource(R.string.dietary_restrictions), Modifier.weight(1f))
                if (vm.canWriteCare) TextButton(onClick = { addRestriction = true }) { Text(stringResource(R.string.add)) }
            }
            when (val r = restrictions) {
                LoadState.Loading -> SkeletonBlock()
                is LoadState.Error -> ErrorState(r.message)
                is LoadState.Ready -> if (r.value.isEmpty()) {
                    Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
                } else {
                    r.value.forEach { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.restriction, style = MediNestTheme.typography.titleSmall)
                                Text("${d.category.label} · ${d.source.label}${d.notes?.let { " · $it" } ?: ""}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            }
                            StatusChip(if (d.isActive) stringResource(R.string.status_active) else stringResource(R.string.status_inactive), if (d.isActive) ClinicalStatus.FollowUp else ClinicalStatus.Info)
                            if (vm.canWriteCare) {
                                TextButton(onClick = { vm.toggleRestriction(d.id, !d.isActive) }) {
                                    Text(stringResource(if (d.isActive) R.string.mark_inactive else R.string.mark_active))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.log_meal), { addMeal = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }

        when (val st = logs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { n ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${n.mealType.label}: ${n.foodItems}", style = MediNestTheme.typography.titleSmall)
                            val meta = listOfNotNull(n.portion, n.caloriesKcal?.let { "$it kcal" }, n.source.label, DATE_TIME.format(n.at)).joinToString(" · ")
                            Text(meta, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            n.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                        }
                        if (vm.canWriteCare) TextButton(onClick = { vm.markInError("nutrition", n.id) }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }

    if (addMeal) {
        var at by remember { mutableStateOf(nowInput()) }
        var meal by remember { mutableStateOf(MealType.BREAKFAST) }
        var foods by remember { mutableStateOf("") }
        var portion by remember { mutableStateOf("") }
        var kcal by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CAREGIVER) }
        CareEntryDialog(stringResource(R.string.log_meal), { addMeal = false }, { vm.addNutrition(at, meal, foods, portion, kcal, notes, source) }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MealType.entries.forEach { m -> FilterChip(m == meal, { meal = m }, { Text(m.label) }) }
            }
            FormField(stringResource(R.string.food_items_label), foods, { foods = it })
            FormField(stringResource(R.string.portion_label), portion, { portion = it })
            FormField(stringResource(R.string.calories_label), kcal, { kcal = it })
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }

    if (addRestriction) {
        var restriction by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(DietaryCategory.MEDICAL_DIET) }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CLINICIAN) }
        CareEntryDialog(stringResource(R.string.add_restriction), { addRestriction = false }, { vm.addRestriction(restriction, category, notes, source) }) {
            FormField(stringResource(R.string.dietary_restrictions), restriction, { restriction = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DietaryCategory.entries.forEach { c -> FilterChip(c == category, { category = c }, { Text(c.label) }) }
            }
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}

// ---------------- Hydration ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HydrationSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val logs by vm.hydration.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val list = (logs as? LoadState.Ready)?.value.orEmpty()
    val summary = CareStats.hydration24h(list, Instant.now())
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatCard(stringResource(R.string.hydration_24h), "${summary.totalMl.roundToInt()} ml", Icons.Filled.Favorite, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
            StatCard("Entries (24h)", summary.count.toString(), Icons.Filled.CheckCircle, MediNestTheme.colors.iconChipGreen, Modifier.weight(1f))
        }
        if (vm.canWriteCare) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                MediNestButton("+250 ml Water", { vm.quickHydration(FluidType.WATER, 250.0) }, kind = ButtonKind.Secondary)
                MediNestButton("+500 ml Water", { vm.quickHydration(FluidType.WATER, 500.0) }, kind = ButtonKind.Secondary)
                MediNestButton("+200 ml ORS", { vm.quickHydration(FluidType.ORAL_REHYDRATION, 200.0) }, kind = ButtonKind.Secondary)
            }
            MediNestButton(stringResource(R.string.log_hydration), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }
        when (val st = logs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { h ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${h.fluidType.label} · ${h.amountMl.roundToInt()} ml", style = MediNestTheme.typography.titleSmall)
                            Text("${DATE_TIME.format(h.at)} · ${h.source.label}", style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            h.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                        }
                        if (vm.canWriteCare) TextButton(onClick = { vm.markInError("hydration", h.id) }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }

    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var fluid by remember { mutableStateOf(FluidType.WATER) }
        var amount by remember { mutableStateOf("250") }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CAREGIVER) }
        CareEntryDialog(stringResource(R.string.log_hydration), { adding = false }, { vm.addHydration(at, fluid, amount, notes, source) }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FluidType.entries.forEach { f -> FilterChip(f == fluid, { fluid = f }, { Text(f.label) }) }
            }
            FormField(stringResource(R.string.fluid_amount_ml), amount, { amount = it })
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}

// ---------------- Symptoms ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SymptomsSection(vm: CareExpansionViewModel = hiltViewModel()) {
    val logs by vm.symptoms.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.log_symptom), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }
        when (val st = logs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { sym ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sym.symptomType, style = MediNestTheme.typography.titleSmall)
                            val meta = listOfNotNull(
                                "${sym.severity}/10 (${sym.severityLabel.label})",
                                sym.durationMin?.let { "${it}m" },
                                sym.source.label,
                                DATE_TIME.format(sym.at),
                            ).joinToString(" · ")
                            Text(meta, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            sym.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                        }
                        val statusColor = when (sym.severityLabel) {
                            SymptomSeverity.SEVERE -> ClinicalStatus.Critical
                            SymptomSeverity.MODERATE -> ClinicalStatus.FollowUp
                            SymptomSeverity.MILD -> ClinicalStatus.Info
                        }
                        StatusChip(sym.status.label, if (sym.status == SymptomStatus.RESOLVED) ClinicalStatus.Healthy else statusColor)
                    }
                    if (vm.canWriteCare) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SymptomStatus.entries.filter { it != sym.status }.forEach { next ->
                                TextButton(onClick = { vm.updateSymptomStatus(sym.id, next) }) { Text(next.label) }
                            }
                            TextButton(onClick = { vm.markInError("symptom", sym.id) }) { Text(stringResource(R.string.entered_in_error)) }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var type by remember { mutableStateOf("") }
        var severity by remember { mutableIntStateOf(4) }
        var duration by remember { mutableStateOf("") }
        var status by remember { mutableStateOf(SymptomStatus.ONGOING) }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.PATIENT_REPORTED) }
        CareEntryDialog(stringResource(R.string.log_symptom), { adding = false }, { vm.addSymptom(at, type, severity, duration, status, notes, source) }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            FormField(stringResource(R.string.symptom_type_label), type, { type = it })
            Text(stringResource(R.string.severity_score_label, severity) + " · ${SymptomSeverity.fromScore(severity).label}", style = MediNestTheme.typography.labelLarge)
            Slider(value = severity.toFloat(), onValueChange = { severity = it.roundToInt() }, valueRange = 1f..10f, steps = 8)
            FormField(stringResource(R.string.duration_opt_min), duration, { duration = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SymptomStatus.entries.forEach { st -> FilterChip(st == status, { status = st }, { Text(st.label) }) }
            }
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}

// ---------------- Physical Activity & Rehabilitation ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhysicalActivitySection(vm: CareExpansionViewModel = hiltViewModel()) {
    val logs by vm.physicalActivity.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val list = (logs as? LoadState.Ready)?.value.orEmpty()
    val summary = CareStats.activity7d(list, Instant.now())
    val sp = MediNestTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            StatCard(stringResource(R.string.activity_7d_min), "${summary.totalMinutes} min", Icons.Filled.Favorite, MediNestTheme.colors.iconChipGreen, Modifier.weight(1f))
            StatCard(stringResource(R.string.activity_7d_sessions), summary.sessionCount.toString(), Icons.Filled.CheckCircle, MediNestTheme.colors.iconChipBlue, Modifier.weight(1f))
        }
        if (vm.canWriteCare) {
            MediNestButton(stringResource(R.string.log_physical_activity), { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Filled.Add)
        }
        when (val st = logs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) {
                EmptyState(stringResource(R.string.none_recorded), "")
            } else st.value.forEach { a ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${a.activityName} (${a.category.label})", style = MediNestTheme.typography.titleSmall)
                            val meta = listOfNotNull(
                                "${a.durationMin} min",
                                a.intensity.label,
                                a.mobilityAid?.let { "Aid: $it" },
                                if (a.painDuring == true) "Pain reported" else null,
                                a.source.label,
                                DATE_TIME.format(a.at),
                            ).joinToString(" · ")
                            Text(meta, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                            a.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                        }
                        if (vm.canWriteCare) TextButton(onClick = { vm.markInError("physical_activity", a.id) }) { Text(stringResource(R.string.entered_in_error)) }
                    }
                }
            }
        }
    }

    if (adding) {
        var at by remember { mutableStateOf(nowInput()) }
        var category by remember { mutableStateOf(ActivityCategory.MOBILITY) }
        var name by remember { mutableStateOf("") }
        var dur by remember { mutableStateOf("20") }
        var intensity by remember { mutableStateOf(ActivityIntensity.LIGHT) }
        var aid by remember { mutableStateOf("") }
        var pain by remember { mutableStateOf(false) }
        var notes by remember { mutableStateOf("") }
        var source by remember { mutableStateOf(EntrySource.CAREGIVER) }
        CareEntryDialog(stringResource(R.string.log_physical_activity), { adding = false }, {
            vm.addPhysicalActivity(at, category, name, dur, intensity, aid, pain, notes, source)
        }) {
            DateTimeField(stringResource(R.string.time_hint), at, { at = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActivityCategory.entries.forEach { c -> FilterChip(c == category, { category = c }, { Text(c.label) }) }
            }
            FormField(stringResource(R.string.activity_name_label), name, { name = it })
            FormField(stringResource(R.string.duration_min), dur, { dur = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ActivityIntensity.entries.forEach { i -> FilterChip(i == intensity, { intensity = i }, { Text(i.label) }) }
            }
            FormField(stringResource(R.string.mobility_aid_label), aid, { aid = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(pain, { pain = it })
                Text(stringResource(R.string.pain_during_label))
            }
            SourceChips(source) { source = it }
            FormField(stringResource(R.string.field_notes), notes, { notes = it })
        }
    }
}
