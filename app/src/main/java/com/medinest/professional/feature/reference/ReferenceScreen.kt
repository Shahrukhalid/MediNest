package com.medinest.professional.feature.reference

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ReferenceText
import com.medinest.professional.core.model.RegionSettings
import com.medinest.professional.core.model.Retrieved
import com.medinest.professional.feature.consultation.DATE_TIME

@Composable
fun ReferenceScreen(vm: ReferenceViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.reference_title), style = MediNestTheme.clinicalType.pageTitle)
        Text(ReferenceText.NOT_PATIENT_RECORD, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        if (vm.canConfigure) RegionCard(settings, vm)
        ui.error?.let { ErrorState(it) }
        ui.info?.let { StatusChip(it, ClinicalStatus.Info) }

        if (!settings.referencesEnabled) {
            Text(stringResource(R.string.reference_disabled), color = MediNestTheme.scheme.onSurfaceVariant)
        } else {
            val selected = ui.selected
            if (selected == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    com.medinest.professional.core.designsystem.component.GlassTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.reference_search_hint)) })
                    MediNestButton(stringResource(R.string.search), { vm.search(query) }, enabled = !ui.busy && query.trim().length >= 2)
                }
                if (ui.busy) SkeletonBlock()
                ui.results?.let { r ->
                    SourceLine(r, settings)
                    if (r.value.isEmpty()) Text(stringResource(R.string.reference_no_results), color = MediNestTheme.scheme.onSurfaceVariant)
                    r.value.take(50).forEach { c ->
                        NeuCard(Modifier.fillMaxWidth(), onClick = { vm.open(c) }) {
                            Text(c.name, style = MediNestTheme.typography.titleSmall)
                            Text("RxCUI ${c.rxcui} · ${c.termType}", style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                TextButton(onClick = vm::back) { Text(stringResource(R.string.back_to_results)) }
                Text(selected.name, style = MediNestTheme.typography.titleMedium)
                if (ui.busy) SkeletonBlock()
                ui.label?.let { r ->
                    SourceLine(r, settings)
                    val label = r.value
                    if (label == null) Text(stringResource(R.string.reference_no_label), color = MediNestTheme.scheme.onSurfaceVariant)
                    else {
                        Text(label.title, style = MediNestTheme.typography.titleSmall)
                        label.effectiveDate?.let { Text(stringResource(R.string.reference_label_date, it), style = MediNestTheme.typography.labelSmall) }
                        label.sections.forEach { sec -> LabelSectionCard(sec.title, sec.text, sec.title == "Adverse reactions") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceLine(r: Retrieved<*>, settings: RegionSettings) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.reference_source, r.source.label), style = MediNestTheme.typography.labelSmall)
        Text(
            stringResource(if (r.fromCache) R.string.reference_retrieved_cached else R.string.reference_retrieved, DATE_TIME.format(r.retrievedAt)),
            style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant,
        )
        if (settings.isForeign(r.source)) Text(ReferenceText.foreignNotice(r.source, settings.countryCode), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.error)
    }
}

@Composable
private fun LabelSectionCard(title: String, text: String, adverse: Boolean) {
    var open by remember(title) { mutableStateOf(false) }
    NeuCard(Modifier.fillMaxWidth(), onClick = { open = !open }) {
        Text(title, style = MediNestTheme.typography.titleSmall)
        if (adverse) Text(ReferenceText.ADVERSE_EVENT_NOTICE, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.error)
        Text(if (open || text.length <= 300) text else text.take(300) + "…", style = MediNestTheme.typography.bodySmall)
    }
}

@Composable
private fun RegionCard(settings: RegionSettings, vm: ReferenceViewModel) {
    var country by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(false) }
    LaunchedEffect(settings) { country = settings.countryCode; enabled = settings.referencesEnabled }
    GlassPanel(Modifier.fillMaxWidth()) {
        SectionHeading(stringResource(R.string.region_settings))
        com.medinest.professional.core.designsystem.component.GlassTextField(country, { country = it.take(2).uppercase() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.region_country)) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.reference_enable), Modifier.weight(1f))
            Switch(enabled, { enabled = it })
        }
        Text(stringResource(R.string.reference_privacy), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            MediNestButton(stringResource(R.string.save), { vm.save(country, enabled) })
            MediNestButton(stringResource(R.string.reference_clear_cache), vm::clearCache, kind = ButtonKind.Secondary)
        }
    }
}
