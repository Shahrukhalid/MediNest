package com.medinest.professional.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.preferences.UserPreferencesRepository
import com.medinest.professional.core.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(prefs: UserPreferencesRepository) : ViewModel() {
    val themeMode: StateFlow<ThemeMode> =
        prefs.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val accent: StateFlow<com.medinest.professional.core.model.AccentTheme> =
        prefs.accent.stateIn(viewModelScope, SharingStarted.Eagerly, com.medinest.professional.core.model.AccentTheme.EMERALD)
}
