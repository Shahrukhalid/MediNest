package com.medinest.professional.feature.settings

import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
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
    private val clinics: com.medinest.professional.core.data.ClinicRepository,
) : ViewModel() {
    val country: StateFlow<String> = prefs.country.map { it ?: java.util.Locale.getDefault().country }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), java.util.Locale.getDefault().country)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val clinic: StateFlow<com.medinest.professional.core.model.Clinic?> = sessions.session
        .flatMapLatest { s -> s?.let { clinics.observeClinic(it.clinicId) } ?: kotlinx.coroutines.flow.flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Changing the country also moves the time zone to that country's main one. */
    fun setCountry(cc: String) = viewModelScope.launch {
        prefs.setCountry(cc)
        com.medinest.professional.core.designsystem.component.PickerData.zoneForCountry(cc)?.let { setTimezoneNow(it) }
    }

    fun setTimezone(tz: String) = viewModelScope.launch { setTimezoneNow(tz) }

    private suspend fun setTimezoneNow(tz: String) {
        val c = clinic.value ?: return
        runCatching { clinics.updateClinic(c.copy(timezone = tz)) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }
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
