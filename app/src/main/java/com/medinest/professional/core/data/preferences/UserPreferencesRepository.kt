package com.medinest.professional.core.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medinest.professional.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Non-sensitive UI preferences only. Clinical data never goes in DataStore. */
@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val themeMode: Flow<ThemeMode> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[THEME_KEY]?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } } ?: ThemeMode.SYSTEM
        }

    /** Per-device opt-in to unlock a locked session with strong biometrics. */
    val biometricUnlock: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[BIOMETRIC_KEY] == true }

    suspend fun setBiometricUnlock(enabled: Boolean) {
        dataStore.edit { it[BIOMETRIC_KEY] = enabled }
    }

    /** Missing on installs made before workspace modes existed; those are clinics. */
    val workspaceMode: Flow<com.medinest.professional.core.model.WorkspaceMode> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p -> com.medinest.professional.core.model.WorkspaceMode.entries.firstOrNull { it.name == p[WORKSPACE_KEY] } ?: com.medinest.professional.core.model.WorkspaceMode.CLINIC }

    suspend fun setWorkspaceMode(mode: com.medinest.professional.core.model.WorkspaceMode) {
        dataStore.edit { it[WORKSPACE_KEY] = mode.name }
    }

    /** ISO country chosen at setup (e.g. "PK"); drives default time zone and invoice currency. */
    val country: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[COUNTRY_KEY] }

    suspend fun setCountry(cc: String?) {
        dataStore.edit { if (cc.isNullOrBlank()) it.remove(COUNTRY_KEY) else it[COUNTRY_KEY] = cc }
    }

    /** Google account used for Drive backup on this device; only the address is kept, never a token. */
    val driveAccountEmail: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[DRIVE_EMAIL_KEY] }

    suspend fun setDriveAccountEmail(email: String?) {
        dataStore.edit { if (email == null) it.remove(DRIVE_EMAIL_KEY) else it[DRIVE_EMAIL_KEY] = email }
    }

    val onboardingSeen: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[ONBOARDING_KEY] == true }

    suspend fun setOnboardingSeen() {
        dataStore.edit { it[ONBOARDING_KEY] = true }
    }

    val accent: Flow<com.medinest.professional.core.model.AccentTheme> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p -> com.medinest.professional.core.model.AccentTheme.entries.firstOrNull { it.name == p[ACCENT_KEY] } ?: com.medinest.professional.core.model.AccentTheme.OCEAN }

    suspend fun setAccent(a: com.medinest.professional.core.model.AccentTheme) {
        dataStore.edit { it[ACCENT_KEY] = a.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_KEY] = mode.name }
    }

    private companion object {
        val THEME_KEY = stringPreferencesKey("theme_mode")
        val ACCENT_KEY = stringPreferencesKey("accent_theme_v2")
        val ONBOARDING_KEY = androidx.datastore.preferences.core.booleanPreferencesKey("onboarding_seen")
        val WORKSPACE_KEY = stringPreferencesKey("workspace_mode")
        val DRIVE_EMAIL_KEY = stringPreferencesKey("drive_account_email")
        val COUNTRY_KEY = stringPreferencesKey("country")
        val BIOMETRIC_KEY = androidx.datastore.preferences.core.booleanPreferencesKey("biometric_unlock")
    }
}
