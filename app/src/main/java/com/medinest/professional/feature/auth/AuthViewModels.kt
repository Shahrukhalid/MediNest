package com.medinest.professional.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AuthRepository
import com.medinest.professional.core.data.LoginResult
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.WorkspaceMode
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Instant
import javax.inject.Inject

data class SetupForm(
    val mode: WorkspaceMode? = null,
    val clinicName: String = "",
    val address: String = "",
    val phone: String = "",
    val email: String = "",
    val workingHours: String = "",
    val timezone: String = ZoneId.systemDefault().id,
    val country: String = java.util.Locale.getDefault().country,
    val fullName: String = "",
    val username: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val role: StaffRole = StaffRole.DOCTOR,
    val saving: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
) : ViewModel() {
    private val _form = MutableStateFlow(SetupForm())
    val form: StateFlow<SetupForm> = _form.asStateFlow()

    fun edit(transform: SetupForm.() -> SetupForm) = _form.update { it.transform().copy(error = null) }

    fun submit() {
        val f = _form.value
        if (f.saving) return
        val mode = f.mode ?: return
        val individual = mode != WorkspaceMode.CLINIC
        val family = mode == WorkspaceMode.FAMILY
        if (f.password != f.confirmPassword) {
            _form.update { it.copy(error = FormError("confirmPassword", "Passwords do not match")) }
            return
        }
        _form.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                // An individual practitioner works alone: one doctor account with administrator rights,
                // and the practice is named after them unless they give it a name.
                val clinicName = when {
                    family -> f.clinicName.ifBlank { f.fullName.trim().substringAfterLast(' ') + " family" }
                    individual -> f.clinicName.ifBlank { f.fullName.trim() }
                    else -> f.clinicName
                }
                val role = if (individual) StaffRole.DOCTOR else f.role
                prefs.setWorkspaceMode(mode)
                prefs.setCountry(f.country)
                auth.completeInitialSetup(
                    Clinic("", clinicName, f.address, f.phone, f.email, f.workingHours, f.timezone, null),
                    NewStaff(f.fullName, f.username, f.password, role, isAdministrator = true),
                )
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                _form.update { it.copy(saving = false, error = e.toFormError()) }
            }
            // On success the root observes the new session and leaves this screen.
        }
    }
}

data class LoginForm(
    val username: String = "",
    val password: String = "",
    val busy: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: AuthRepository,
    sessions: SessionManager,
    prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
) : ViewModel() {
    /** Offer biometric unlock only for an in-memory locked session on a device where the user opted in. */
    val biometricOffer: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(prefs.biometricUnlock, sessions.session) { enabled, current ->
        enabled && current == null && sessions.resumable() != null
    }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    fun biometricSucceeded() = viewModelScope.launch {
        val ok = runCatching { auth.resumeWithBiometric() }.getOrDefault(false)
        if (!ok) _form.update { it.copy(message = "Sign in with your password") }
    }

    fun biometricFailed(message: String?) { if (message != null) _form.update { it.copy(message = message) } }

    private val _form = MutableStateFlow(LoginForm(username = sessions.lastUsername.orEmpty()))
    val form: StateFlow<LoginForm> = _form.asStateFlow()

    fun edit(transform: LoginForm.() -> LoginForm) = _form.update { it.transform().copy(message = null) }

    fun submit() {
        val f = _form.value
        if (f.busy) return
        if (f.username.isBlank() || f.password.isEmpty()) {
            _form.update { it.copy(message = "Enter your username and password") }
            return
        }
        _form.update { it.copy(busy = true) }
        viewModelScope.launch {
            val result = runCatching { auth.login(f.username, f.password) }.getOrElse { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            }
            val message = when (result) {
                is LoginResult.Success -> null
                LoginResult.InvalidCredentials -> "Invalid username or password"
                LoginResult.Inactive -> "This account has been deactivated. Contact your administrator."
                is LoginResult.LockedOut -> "Too many attempts. Try again after ${TIME.format(Instant.ofEpochMilli(result.untilEpochMs))}."
                null -> "Sign-in failed. Please try again."
            }
            _form.update { it.copy(busy = false, password = "", message = message) }
        }
    }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    }
}
