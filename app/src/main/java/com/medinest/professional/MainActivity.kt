package com.medinest.professional

import android.os.Bundle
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
/** FragmentActivity (a ComponentActivity) so the system biometric prompt can attach. */
class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var sessions: SessionManager
    @Inject lateinit var documentStore: com.medinest.professional.core.files.DocumentStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLink(intent)
        // Remove plaintext render files left behind if the app was killed while a PDF was open.
        if (savedInstanceState == null) {
            documentStore.clearRenderCache()
            com.medinest.professional.feature.patients.EmergencyCardImage.clearShared(this)
        }
        // Keep patient data out of screenshots and the recent-apps preview in release builds.
        if (!BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val accent by viewModel.accent.collectAsStateWithLifecycle()
            MediNestTheme(themeMode = themeMode, accent = accent) {
                AppRoot()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    /** A patient alert was tapped: open that patient once someone is signed in (access is checked there). */
    private fun handleLink(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(com.medinest.professional.core.data.MedicineWidget.EXTRA_QUICK_LOG, false) == true) {
            intent.removeExtra(com.medinest.professional.core.data.MedicineWidget.EXTRA_QUICK_LOG)
            com.medinest.professional.feature.analytics.QuickLogRequest.open.value = true
        }
        intent?.getStringExtra(com.medinest.professional.core.data.DeepLinks.EXTRA_PATIENT)?.let {
            com.medinest.professional.core.data.DeepLinks.pendingPatient.value = it
            intent.removeExtra(com.medinest.professional.core.data.DeepLinks.EXTRA_PATIENT)
        }
        intent?.getStringExtra(com.medinest.professional.core.data.DeepLinks.EXTRA_APPOINTMENT)?.let {
            com.medinest.professional.core.data.DeepLinks.pendingAppointment.value = it
            intent.removeExtra(com.medinest.professional.core.data.DeepLinks.EXTRA_APPOINTMENT)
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
