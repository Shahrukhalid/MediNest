package com.medinest.professional

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.ui.MainViewModel
import android.view.WindowManager
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.ui.AppRoot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var sessions: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Keep patient data out of screenshots and the recent-apps preview in release builds.
        if (!BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            MediNestTheme(themeMode = themeMode) {
                AppRoot()
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        sessions.touch()
    }

    override fun onStart() {
        super.onStart()
        sessions.lockIfIdle()
    }
}
