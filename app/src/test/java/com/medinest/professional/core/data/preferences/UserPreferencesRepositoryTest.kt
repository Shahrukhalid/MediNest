package com.medinest.professional.core.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.medinest.professional.core.model.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UserPreferencesRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun repo(scope: TestScope) = UserPreferencesRepository(
        PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { java.io.File(tmp.root, "prefs.preferences_pb") },
    )

    @Test
    fun defaultsToSystemTheme() = runTest(UnconfinedTestDispatcher()) {
        assertEquals(ThemeMode.SYSTEM, repo(this).themeMode.first())
    }

    @Test
    fun persistsSelectedTheme() = runTest(UnconfinedTestDispatcher()) {
        val r = repo(this)
        r.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, r.themeMode.first())
        r.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, r.themeMode.first())
    }
}
