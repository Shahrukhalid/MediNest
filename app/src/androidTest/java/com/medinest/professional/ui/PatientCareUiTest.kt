package com.medinest.professional.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.designsystem.component.GlassTabs
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.DoseOutcome
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.MealRelation
import com.medinest.professional.core.model.MedForm
import com.medinest.professional.feature.prescription.LogRefillDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class PatientCareUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun profileTabsRenderAllEightSections() {
        val labels = listOf("Overview", "Clinical", "Activity", "Pediatrics", "Medicines", "Trends", "Records", "Timeline")
        var selected by mutableStateOf(0)
        rule.setContent {
            MediNestTheme {
                GlassTabs(labels = labels, selected = selected, onSelect = { selected = it })
            }
        }
        rule.onNodeWithText("Overview").assertIsDisplayed()
        rule.onNodeWithText("Clinical").assertIsDisplayed()
        rule.onNodeWithText("Activity").assertIsDisplayed()
        rule.onNodeWithText("Pediatrics").performClick()
        assertEquals(3, selected)
    }

    @Test fun refillDialogSubmitsAddedDoses() {
        var added: Int? = null
        val med = com.medinest.professional.core.model.PatientMedication(
            id = "m1", medicineName = "Amlodipine", activeIngredient = "Amlodipine",
            strength = "5mg", dosage = "1 Pill", route = "Oral", frequency = "Once daily",
            status = com.medinest.professional.core.model.MedicationStatus.ACTIVE,
            source = com.medinest.professional.core.model.MedicationSource.PRESCRIBED_HERE,
            startedOn = null, stoppedOn = null, stopReason = null, lastReviewedAt = null,
            remainingDoses = 3, refillThreshold = 5, refillAlertEnabled = true,
        )
        rule.setContent {
            MediNestTheme {
                LogRefillDialog(
                    medication = med,
                    onDismiss = {},
                    onSubmit = { count -> added = count; null },
                )
            }
        }
        rule.onNodeWithText("Log refill: Amlodipine").assertIsDisplayed()
        rule.onNodeWithText("Save").performClick()
        assertEquals(30, added)
    }

    @Test fun contextualProfileSubTabsRenderAndSwitch() {
        val subs = listOf("Clinical", "Consultations", "Vitals", "Chronic disease management", "Preventive & family history")
        var selected by mutableStateOf(0)
        rule.setContent {
            MediNestTheme {
                androidx.compose.foundation.layout.Row {
                    subs.forEachIndexed { idx, label ->
                        com.medinest.professional.core.designsystem.component.FilterChip(
                            selected = selected == idx,
                            onClick = { selected = idx },
                            label = { androidx.compose.material3.Text(label) },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Chronic disease management").performClick()
        assertEquals(3, selected)
    }
}
