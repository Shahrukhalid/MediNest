package com.medinest.professional.feature.documents

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.AiGeneratedBadge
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
import com.medinest.professional.core.model.LabMath
import com.medinest.professional.core.model.LabResult
import com.medinest.professional.core.model.RefStatus
import com.medinest.professional.core.model.ResultSource
import com.medinest.professional.feature.ai.AiAnalysisCard
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import java.time.format.DateTimeFormatter

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

private fun Double?.str() = this?.let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() }.orEmpty()

@Composable
fun LabReportScreen(openDocument: (String) -> Unit, vm: LabReportViewModel = hiltViewModel()) {
    val report by vm.report.collectAsStateWithLifecycle()
    val ed by vm.editor.collectAsStateWithLifecycle()
    val previous by vm.previous.collectAsStateWithLifecycle()
    var confirmVerify by remember { mutableStateOf(false) }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        val r = (report as? LoadState.Ready)?.value
        when {
            report is LoadState.Loading || !ed.loaded -> SkeletonBlock()
            report is LoadState.Error -> ErrorState((report as LoadState.Error).message)
            r == null -> ErrorState(stringResource(R.string.lab_not_found))
            else -> {
                val verified = vm.isVerified(r)
                val editable = !verified && vm.canEnter
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text("${r.category.label} · ${r.reportDate.format(DAY)}", style = MediNestTheme.typography.headlineSmall)
                    Text(r.labName ?: stringResource(R.string.lab_unspecified), style = MediNestTheme.typography.bodySmall)
                    Row(Modifier.padding(top = sp.sm), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        StatusChip(
                            if (verified) stringResource(R.string.verified_by, r.verifiedByName ?: "—", r.verifiedAt?.let { DATE_TIME.format(it) } ?: "")
                            else stringResource(R.string.awaiting_verification),
                            if (verified) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
                        )
                    }
                    r.documentId?.let { id -> TextButton(onClick = { openDocument(id) }) { Text(stringResource(R.string.open_source_document)) } }
                }
                if (!verified) Text(stringResource(R.string.lab_verify_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                ed.info?.let { StatusChip(it, ClinicalStatus.Healthy) }
                ed.error?.let { ErrorState(it.message) }

                SectionHeading(stringResource(R.string.results))
                if (ed.rows.isEmpty()) Text(stringResource(R.string.no_results_yet), color = MediNestTheme.scheme.onSurfaceVariant)
                ed.rows.forEachIndexed { i, row ->
                    if (editable) EditableRow(i, row, vm) else ResultRow(row, previous.let { vm.change(row) })
                }
                if (editable) {
                    MediNestButton(stringResource(R.string.add_result), vm::addRow, kind = ButtonKind.Secondary, icon = Icons.Filled.Add)
                    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        MediNestButton(stringResource(R.string.save_draft), { vm.save(false) }, kind = ButtonKind.Secondary, enabled = !ed.saving)
                        MediNestButton(stringResource(R.string.verify_and_save), { confirmVerify = true }, enabled = !ed.saving && ed.rows.isNotEmpty())
                    }
                }
                Text(stringResource(R.string.lab_reference_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                if (verified) LabAiSection(vm)
            }
        }
    }
    if (confirmVerify) GlassAlertDialog(
        onDismissRequest = { confirmVerify = false },
        title = { Text(stringResource(R.string.verify_and_save)) },
        text = { Text(stringResource(R.string.verify_body)) },
        confirmButton = { TextButton(onClick = { vm.save(true); confirmVerify = false }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = { confirmVerify = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun EditableRow(i: Int, row: LabResult, vm: LabReportViewModel) {
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip(
                if (row.source == ResultSource.OCR) stringResource(R.string.from_ocr_page, row.sourcePage ?: 1) else stringResource(R.string.manual_entry),
                if (row.source == ResultSource.OCR) ClinicalStatus.Info else ClinicalStatus.Healthy,
            )
            Text("", Modifier.weight(1f))
            TextButton(onClick = { vm.removeRow(i) }) { Text(stringResource(R.string.remove)) }
        }
        row.rawLine?.let { Text(stringResource(R.string.source_text, it), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant) }
        Cell(stringResource(R.string.test_name), row.testName, Modifier.fillMaxWidth()) { v -> vm.edit(i) { copy(testName = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cell(stringResource(R.string.value), row.valueText, Modifier.weight(1f)) { v -> vm.edit(i) { copy(valueText = v) } }
            Cell(stringResource(R.string.unit), row.unit, Modifier.weight(1f)) { v -> vm.edit(i) { copy(unit = v) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cell(stringResource(R.string.ref_low), row.refLow.str(), Modifier.weight(1f), numeric = true) { v -> vm.edit(i) { copy(refLow = v.replace(',', '.').toDoubleOrNull()) } }
            Cell(stringResource(R.string.ref_high), row.refHigh.str(), Modifier.weight(1f), numeric = true) { v -> vm.edit(i) { copy(refHigh = v.replace(',', '.').toDoubleOrNull()) } }
            Cell(stringResource(R.string.lab_flag), row.labFlag, Modifier.weight(0.7f)) { v -> vm.edit(i) { copy(labFlag = v.take(4).uppercase()) } }
        }
    }
}

@Composable
private fun Cell(label: String, value: String, modifier: Modifier, numeric: Boolean = false, onChange: (String) -> Unit) {
    com.medinest.professional.core.designsystem.component.GlassTextField(
        value, onChange, modifier, label = { Text(label, style = MediNestTheme.typography.bodySmall) }, singleLine = true,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
    )
}

@Composable
private fun ResultRow(r: LabResult, change: LabMath.Change?) {
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.testName, style = MediNestTheme.typography.titleSmall)
                Text(
                    "${r.valueText} ${r.unit}".trim() + if (r.refText.isNotBlank() || r.refLow != null || r.refHigh != null)
                        "  (" + stringResource(R.string.lab_ref, r.refText.ifBlank { "${r.refLow.str()}–${r.refHigh.str()}" }) + ")" else "",
                    style = MediNestTheme.clinicalType.medicalUnit,
                )
                LabRangeBar(r, Modifier.fillMaxWidth().padding(vertical = 6.dp))
                if (r.labFlag.isNotBlank()) Text(stringResource(R.string.lab_printed_flag, r.labFlag), style = MediNestTheme.typography.labelSmall)
                change?.let {
                    val sign = if (it.delta > 0) "+" else ""
                    Text(
                        stringResource(R.string.change_vs_previous, it.previous.str(), it.previousDate.format(DAY), "$sign${it.delta.str()}", it.percent?.let { p -> "$sign$p%" } ?: "—"),
                        style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant,
                    )
                }
            }
            when (LabMath.refStatus(r)) {
                RefStatus.ABOVE -> StatusChip(stringResource(R.string.above_lab_ref), ClinicalStatus.FollowUp)
                RefStatus.BELOW -> StatusChip(stringResource(R.string.below_lab_ref), ClinicalStatus.FollowUp)
                RefStatus.WITHIN -> StatusChip(stringResource(R.string.within_lab_ref), ClinicalStatus.Healthy)
                RefStatus.UNKNOWN -> Unit
            }
        }
    }
}

/** Steps 13–16: AI explains verified values; the result stays a draft until a clinician approves it. */
@Composable
private fun LabAiSection(vm: LabReportViewModel) {
    val st by vm.aiState.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    SectionHeading(stringResource(R.string.lab_ai_title))
    GlassPanel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.lab_origin_legend), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Row(Modifier.padding(top = sp.xs), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusChip(stringResource(R.string.origin_verified), ClinicalStatus.Healthy)
            StatusChip(stringResource(R.string.origin_calculated), ClinicalStatus.Info)
            StatusChip(stringResource(R.string.origin_ai), ClinicalStatus.FollowUp)
        }
        if (vm.canUseAi) {
            if (st.busy) {
                AiGeneratedBadge()
                Text(st.streaming.ifEmpty { "…" }, style = MediNestTheme.clinicalType.document)
                TextButton(onClick = vm::stopAi) { Text(stringResource(R.string.ai_stop)) }
            } else {
                MediNestButton(stringResource(R.string.lab_ai_explain), vm::explain, modifier = Modifier.padding(top = sp.sm))
            }
            Text(stringResource(R.string.lab_ai_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
        st.error?.let { ErrorState(it) }
        st.info?.let { StatusChip(it, ClinicalStatus.Info) }
    }
    analyses.forEach { a -> AiAnalysisCard(a, vm.canReview, { vm.review(a.id, it) }) }
}

/**
 * Where a value sits against the lab's own range: the reference band in the middle third, the value as a dot.
 * Shown only when the lab printed both limits and the value is a number. Values far outside are pinned to the ends.
 */
@Composable
internal fun LabRangeBar(r: LabResult, modifier: Modifier = Modifier) {
    val v = r.valueNum ?: return
    val lo = r.refLow ?: return
    val hi = r.refHigh ?: return
    if (hi <= lo) return
    val pos = LabMath.rangePosition(v, lo, hi)
    val status = LabMath.refStatus(r)
    val track = MediNestTheme.scheme.surfaceVariant
    val band = MediNestTheme.colors.success.copy(alpha = 0.35f)
    val dot = if (status == RefStatus.WITHIN) MediNestTheme.colors.success else MediNestTheme.colors.warning
    val desc = stringResource(R.string.lab_range_desc, r.valueText, r.refLow.str(), r.refHigh.str())
    androidx.compose.foundation.Canvas(modifier.height(12.dp).semantics { contentDescription = desc }) {
        val h = size.height / 3f
        val y = size.height / 2f
        drawRoundRect(track, topLeft = androidx.compose.ui.geometry.Offset(0f, y - h / 2), size = androidx.compose.ui.geometry.Size(size.width, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
        drawRect(band, topLeft = androidx.compose.ui.geometry.Offset(size.width / 3f, y - h / 2), size = androidx.compose.ui.geometry.Size(size.width / 3f, h))
        drawCircle(dot, radius = size.height / 2f, center = androidx.compose.ui.geometry.Offset(pos.toFloat() * size.width, y))
    }
}
