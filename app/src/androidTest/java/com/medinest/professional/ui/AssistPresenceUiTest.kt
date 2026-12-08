package com.medinest.professional.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.medinest.professional.core.designsystem.theme.LocalReducedMotion
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.feature.ai.AssistMood
import com.medinest.professional.feature.ai.AssistPresence
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the 2.4.0–2.5.0 crash: the presence's entrance starts its glowing core at size zero, and
 * drawing a radial gradient with radius 0 throws. Motion is forced on (CI emulators disable animations, which
 * would hide the bug) and the entrance is stepped frame by frame through every mood.
 */
@RunWith(AndroidJUnit4::class)
class AssistPresenceUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun presence_draws_through_its_entrance() {
        var mood by mutableStateOf(AssistMood.READY)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MediNestTheme {
                CompositionLocalProvider(LocalReducedMotion provides false) {
                    AssistPresence("Hello", "How can I help you today?", mood)
                }
            }
        }
        repeat(40) { rule.mainClock.advanceTimeByFrame() }
        mood = AssistMood.THINKING
        repeat(20) { rule.mainClock.advanceTimeByFrame() }
        mood = AssistMood.RESPONDING
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("Hello").assertIsDisplayed()
    }
}
