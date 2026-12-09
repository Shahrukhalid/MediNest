package com.medinest.professional.feature.auth

import kotlinx.coroutines.flow.first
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
    /** Personal and doctor setups may skip the sign-in password; a clinic always needs one. */
    val usePassword: Boolean = false,
    /** Personal & family: the owner's date of birth (YYYY-MM-DD). When given, they are added as the first family member. */
    val ownerBirthDate: String = "",
    /** Google account linked during setup (name and email filled from it; Drive backup ready). */
    val google: String? = null,
    val googleBusy: Boolean = false,
    val saving: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
    private val drive: com.medinest.professional.core.data.DriveBackupRepository,
    private val secrets: com.medinest.professional.core.data.SecretStore,
    private val patients: com.medinest.professional.core.data.PatientRepository,
) : ViewModel() {
    private val _form = MutableStateFlow(SetupForm())

    /** Links the Google account picked in Google's sheet: fills name and email, and remembers it for Drive backup. */
    fun googleLinked(token: String) {
        _form.update { it.copy(googleBusy = true, error = null) }
        viewModelScope.launch {
            runCatching { drive.connect(token) }
                .onSuccess { a -> _form.update { f -> f.copy(google = a.email, googleBusy = false, email = f.email.ifBlank { a.email }, fullName = f.fullName.ifBlank { a.displayName.orEmpty() }) } }
                .onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e; googleFailed(e.message ?: "Google sign-in failed") }
        }
    }

    fun googleFailed(message: String) = _form.update { it.copy(googleBusy = false, error = FormError(null, message)) }
    val form: StateFlow<SetupForm> = _form.asStateFlow()

    fun edit(transform: SetupForm.() -> SetupForm) = _form.update { it.transform().copy(error = null) }

    fun submit() {
        val f = _form.value
        if (f.saving) return
        val mode = f.mode ?: return
        val individual = mode != WorkspaceMode.CLINIC
        val family = mode == WorkspaceMode.FAMILY
        val passwordless = individual && !f.usePassword
        if (!passwordless && f.password != f.confirmPassword) {
            _form.update { it.copy(error = FormError("confirmPassword", "Passwords do not match")) }
            return
        }
        val ownerDob = if (family && f.ownerBirthDate.isNotBlank()) {
            runCatching { java.time.LocalDate.parse(f.ownerBirthDate.trim()) }.getOrNull()
                ?: return _form.update { it.copy(error = FormError("ownerBirthDate", "Use YYYY-MM-DD")) }
        } else null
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
                // Without a password the app keeps a random sign-in secret, encrypted with the device key, and signs
                // in by itself; the user can set a real password later under Settings.
                val username = if (passwordless) "owner" + (1000..9999).random() else f.username
                val password = if (passwordless) QuickSignIn.newSecret() else f.password
                prefs.setWorkspaceMode(mode)
                prefs.setCountry(f.country)
                if (passwordless) secrets.put(QuickSignIn.KEY, "$username\n$password")
                try {
                    auth.completeInitialSetup(
                        Clinic("", clinicName, f.address, f.phone, f.email, f.workingHours, f.timezone, null),
                        NewStaff(f.fullName, username, password, role, isAdministrator = true),
                    )
                } catch (e: Exception) { if (passwordless) secrets.put(QuickSignIn.KEY, null); throw e }
                // "Just me": the owner becomes the first family member, so medicines and reminders work straight away.
                // A failure here never undoes the setup; they can add themselves from Family later.
                if (ownerDob != null) runCatching {
                    patients.register(com.medinest.professional.core.model.PatientDraft(fullName = f.fullName.trim(), dateOfBirth = ownerDob, phone = f.phone, email = f.email), confirmedNotDuplicate = true)
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                _form.update { it.copy(saving = false, error = e.toFormError()) }
            }
            // On success the root observes the new session and leaves this screen.
        }
    }
}

/** Sign-in for people who chose not to set a password (personal and doctor setups). */
object QuickSignIn {
    const val KEY = "quick_sign_in"
    fun newSecret(): String {
        val r = java.security.SecureRandom()
        val chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..30).map { chars[r.nextInt(chars.length)] }.joinToString("") + r.nextInt(10)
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
    private val prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
    private val secrets: com.medinest.professional.core.data.SecretStore,
) : ViewModel() {
    /** Password-free setup with the fingerprint lock on: waiting for the fingerprint before opening. */
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    /** Fingerprint accepted on the lock screen of a password-free setup. */
    fun unlockQuick() { _locked.value = false; quickSignIn() }

    /** True while signing in automatically for a password-free personal setup. */
    val quick: Boolean = runCatching { secrets.get(QuickSignIn.KEY) }.getOrNull() != null

    fun biometricSucceeded() = viewModelScope.launch {
        val ok = runCatching { auth.resumeWithBiometric() }.getOrDefault(false)
        if (!ok) _form.update { it.copy(message = "Sign in with your password") }
    }

    fun biometricFailed(message: String?) { if (message != null) _form.update { it.copy(message = message) } }

    private val _form = MutableStateFlow(LoginForm(username = sessions.lastUsername.orEmpty(), busy = quick))
    val form: StateFlow<LoginForm> = _form.asStateFlow()

    init {
        if (quick) viewModelScope.launch {
            // With "Unlock with fingerprint" on, a password-free setup asks for the fingerprint before opening.
            if (runCatching { prefs.biometricUnlock.first() }.getOrDefault(false)) _locked.value = true else quickSignIn()
        }
    }

    private fun quickSignIn() {
        viewModelScope.launch {
            val (u, p) = (runCatching { secrets.get(QuickSignIn.KEY) }.getOrNull() ?: return@launch).split("\n", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val r = runCatching { auth.login(u, p) }.getOrNull()
            // A password set later (or a changed account) makes the stored secret stale: forget it and show the form.
            if (r !is LoginResult.Success) { secrets.put(QuickSignIn.KEY, null); _form.update { it.copy(busy = false, username = u, message = "Sign in with your password") } }
        }
    }
    /** Offer biometric unlock only for an in-memory locked session on a device where the user opted in. */
    val biometricOffer: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(prefs.biometricUnlock, sessions.session) { enabled, current ->
        enabled && current == null && sessions.resumable() != null
    }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)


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
