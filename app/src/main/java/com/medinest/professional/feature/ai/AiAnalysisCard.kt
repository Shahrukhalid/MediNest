package com.medinest.professional.feature.ai

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.AiGeneratedBadge
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AiAnalysis
import com.medinest.professional.core.model.AnalysisStatus
import com.medinest.professional.feature.consultation.DATE_TIME

/** An AI-generated analysis, always labelled as AI output with its review status, sources and review actions. */
@Composable
fun AiAnalysisCard(a: AiAnalysis, canReview: Boolean, onReview: (Boolean) -> Unit, collapsed: Boolean = true) {
    var expanded by remember(a.id) { mutableStateOf(!collapsed) }
    var showSources by remember(a.id) { mutableStateOf(false) }
    NeuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AiGeneratedBadge()
            Text("", Modifier.weight(1f))
            StatusChip(
                when (a.status) {
                    AnalysisStatus.DRAFT -> stringResource(R.string.ai_status_draft)
                    AnalysisStatus.APPROVED -> stringResource(R.string.ai_status_approved, a.reviewedByName ?: "—")
                    AnalysisStatus.REJECTED -> stringResource(R.string.ai_status_rejected, a.reviewedByName ?: "—")
                },
                when (a.status) { AnalysisStatus.APPROVED -> ClinicalStatus.Healthy; AnalysisStatus.REJECTED -> ClinicalStatus.Critical; else -> ClinicalStatus.FollowUp },
            )
        }
        Text(listOfNotNull(DATE_TIME.format(a.createdAt), a.reviewedAt?.let { stringResource(R.string.ai_reviewed_at, DATE_TIME.format(it)) }).joinToString(" · "),
            style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        val long = a.content.length > 500
        Text(if (expanded || !long) a.content else a.content.take(500) + "…", style = MediNestTheme.clinicalType.document)
        Row {
            if (long) TextButton(onClick = { expanded = !expanded }) { Text(stringResource(if (expanded) R.string.show_less else R.string.show_more)) }
            if (a.sources.isNotEmpty()) TextButton(onClick = { showSources = !showSources }) { Text(stringResource(R.string.ai_sources, a.sources.size)) }
        }
        if (showSources) a.sources.forEach { s -> Text("• ${s.kind}: ${s.description}${s.date?.let { " ($it)" } ?: ""}", style = MediNestTheme.typography.labelSmall) }
        if (canReview && a.status == AnalysisStatus.DRAFT) Row {
            TextButton(onClick = { onReview(true) }) { Text(stringResource(R.string.ai_approve)) }
            TextButton(onClick = { onReview(false) }) { Text(stringResource(R.string.ai_reject)) }
        }
    }
}
