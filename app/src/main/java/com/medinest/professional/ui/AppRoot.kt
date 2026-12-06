package com.medinest.professional.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AuthRepository
import com.medinest.professional.core.designsystem.component.GradientBackground
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.auth.LoginScreen
import com.medinest.professional.feature.auth.SetupScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RootState {
    data object Loading : RootState
    data object Onboarding : RootState
    data object NeedsSetup : RootState
    data object Locked : RootState
    data class Unlocked(val session: Session) : RootState
}

@HiltViewModel
class AppRootViewModel @Inject constructor(
    auth: AuthRepository,
    private val sessions: SessionManager,
    private val prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
) : ViewModel() {
    val state: StateFlow<RootState> = combine(auth.isSetupComplete, sessions.session, prefs.onboardingSeen) { setup, session, seen ->
        when {
            !setup && !seen -> RootState.Onboarding
            !setup -> RootState.NeedsSetup
            session == null -> RootState.Locked
            else -> RootState.Unlocked(session)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)

    fun finishOnboarding() { viewModelScope.launch { prefs.setOnboardingSeen() } }

    init {
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                sessions.lockIfIdle()
            }
        }
    }
}

@Composable
fun AppRoot(viewModel: AppRootViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reduced = MediNestTheme.reducedMotion
    AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = { if (reduced) fadeIn(snap()) togetherWith fadeOut(snap()) else fadeIn() togetherWith fadeOut() },
        label = "root",
    ) { s ->
        when (s) {
            RootState.Loading -> GradientBackground { SkeletonBlock() }
            RootState.Onboarding -> com.medinest.professional.feature.onboarding.OnboardingScreen(viewModel::finishOnboarding)
            RootState.NeedsSetup -> SetupScreen()
            RootState.Locked -> LoginScreen()
            is RootState.Unlocked -> MediNestAppShell(s.session)
        }
    }
}
