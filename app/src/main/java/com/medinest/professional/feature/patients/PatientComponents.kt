package com.medinest.professional.feature.patients

import com.medinest.professional.core.designsystem.component.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.model.PatientSummary
import com.medinest.professional.core.model.Sex
import java.time.LocalDate

/** Initials avatar. Patient photos arrive with encrypted file storage (Phase 6). */
@Composable
fun PatientAvatar(name: String, size: Dp = 48.dp) {
    val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    val palettes = listOf(
        com.medinest.professional.core.designsystem.theme.BrandGradients.Primary,
        com.medinest.professional.core.designsystem.theme.BrandGradients.Accent,
        com.medinest.professional.core.designsystem.theme.BrandGradients.AiGlow,
    )
    val g = palettes[Math.floorMod(name.hashCode(), palettes.size)]
    Box(
        Modifier.size(size)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(g), CircleShape)
            .padding(2.dp)
            .background(MediNestTheme.scheme.surface, CircleShape)
            .padding(2.dp)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(g.map { it.copy(alpha = 0.22f) }), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, color = MediNestTheme.scheme.onSurface, style = MediNestTheme.typography.titleMedium.copy(fontSize = (size.value * 0.36f).sp))
    }
}

@Composable
fun sexLabel(sex: Sex): String = stringResource(
    when (sex) {
        Sex.FEMALE -> R.string.sex_female
        Sex.MALE -> R.string.sex_male
        Sex.INTERSEX -> R.string.sex_intersex
        Sex.UNKNOWN -> R.string.sex_unknown
    },
)

@Composable
fun severityLabel(s: AllergySeverity): String = stringResource(
    when (s) {
        AllergySeverity.MILD -> R.string.severity_mild
        AllergySeverity.MODERATE -> R.string.severity_moderate
        AllergySeverity.SEVERE -> R.string.severity_severe
        AllergySeverity.UNKNOWN -> R.string.severity_unknown
    },
)

@Composable
fun PatientCard(summary: PatientSummary, today: LocalDate, onClick: () -> Unit, showAllergies: Boolean) {
    val p = summary.patient
    NeuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md)) {
            PatientAvatar(p.fullName)
            Column(Modifier.weight(1f)) {
                Text(p.fullName, style = MediNestTheme.clinicalType.patientName)
                Text(
                    "${PatientAge.describe(p.dateOfBirth, today)} · ${sexLabel(p.sex)} · ${p.displayId}",
                    style = MediNestTheme.typography.bodySmall,
                    color = MediNestTheme.scheme.onSurfaceVariant,
                )
            }
            if (showAllergies && summary.activeAllergyCount > 0) {
                StatusChip(stringResource(R.string.allergies_count, summary.activeAllergyCount), ClinicalStatus.Critical)
            }
        }
    }
}

/** Small labelled value tile used in the profile header (Age / Sex / Blood group). */
@Composable
fun InfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .glass(MediNestTheme.shapes.medium)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Text(value, style = MediNestTheme.typography.titleSmall)
    }
}
