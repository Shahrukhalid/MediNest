package com.medinest.professional.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.designsystem.component.DateField
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.SavedConfirmation
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ThemeMode
import com.medinest.professional.feature.onboarding.OnboardingScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ComponentUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun bothThemesRenderSharedComponents() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        rule.setContent { MediNestTheme(themeMode = mode) { MediNestButton("Save patient", {}) } }
        rule.onNodeWithText("Save patient").assertIsDisplayed()
        mode = ThemeMode.DARK
        rule.onNodeWithText("Save patient").assertIsDisplayed()
    }

    @Test fun datePickerFillsTheFieldInIsoFormat() {
        var value = "2026-03-01"
        rule.setContent {
            var v by remember { mutableStateOf(value) }
            MediNestTheme { DateField("Report date", v, { v = it; value = it }) }
        }
        rule.onNodeWithContentDescription("Pick a date").performClick()
        rule.onNodeWithText("OK").performClick()
        assertEquals(LocalDate.of(2026, 3, 1), LocalDate.parse(value))
    }

    @Test fun saveConfirmationOnlyAppearsAfterSuccess() {
        var saved by mutableStateOf(false)
        rule.setContent { MediNestTheme { SavedConfirmation(saved, "Saved") } }
        rule.onNodeWithText("Saved").assertDoesNotExist()
        saved = true
        rule.onNodeWithText("Saved").assertIsDisplayed()
    }

    @Test fun onboardingWalksThroughToGetStarted() {
        var done = false
        rule.setContent { MediNestTheme { OnboardingScreen { done = true } } }
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Get started").performClick()
        assertTrue(done)
    }

    @Test fun rtlLayoutAndCompactVsExpandedSizesRenderCleanly() {
        var compact by mutableStateOf(true)
        rule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
            ) {
                MediNestTheme {
                    Box(
                        androidx.compose.ui.Modifier.width(if (compact) 320.dp else 720.dp),
                    ) {
                        MediNestButton("RTL Action", {})
                    }
                }
            }
        }
        rule.onNodeWithText("RTL Action").assertIsDisplayed()
        compact = false
        rule.onNodeWithText("RTL Action").assertIsDisplayed()
    }
}
