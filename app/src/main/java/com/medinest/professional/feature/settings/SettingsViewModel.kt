package com.medinest.professional.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AuthRepository
import com.medinest.professional.core.data.preferences.UserPreferencesRepository
import com.medinest.professional.core.model.ThemeMode
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: UserPreferencesRepository,
    private val auth: AuthRepository,
    private val sessions: SessionManager,
) : ViewModel() {
    val workspaceMode: StateFlow<com.medinest.professional.core.model.WorkspaceMode> =
        prefs.workspaceMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.medinest.professional.core.model.WorkspaceMode.CLINIC)

    fun setWorkspaceMode(mode: com.medinest.professional.core.model.WorkspaceMode) = viewModelScope.launch { prefs.setWorkspaceMode(mode) }

    val themeMode: StateFlow<ThemeMode> =
        prefs.themeMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)

    val biometricUnlock: StateFlow<Boolean> =
        prefs.biometricUnlock.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Enabling is only called after a successful biometric prompt in the UI. */
    fun setBiometric(enabled: Boolean) {
        viewModelScope.launch { prefs.setBiometricUnlock(enabled) }
    }

    val accent: StateFlow<com.medinest.professional.core.model.AccentTheme> =
        prefs.accent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.medinest.professional.core.model.AccentTheme.OCEAN)

    fun onAccentSelected(a: com.medinest.professional.core.model.AccentTheme) {
        viewModelScope.launch { prefs.setAccent(a) }
    }

    fun onThemeSelected(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    /** Lock keeps the username for quick re-entry; sign out is audited. Both clear the in-memory session. */
    fun lockNow() = sessions.lock()

    fun signOut() {
        viewModelScope.launch { auth.logout() }
    }
}
