package com.medinest.professional.feature.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ClinicRepository
import com.medinest.professional.core.data.StaffRepository
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.NewStaff
import com.medinest.professional.core.model.StaffMember
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface StaffListState {
    data object Loading : StaffListState
    data class Ready(val members: List<StaffMember>, val selfId: String?) : StaffListState
    data class Error(val message: String) : StaffListState
}

data class NewStaffForm(
    val open: Boolean = false,
    val fullName: String = "",
    val username: String = "",
    val password: String = "",
    val role: StaffRole = StaffRole.NURSE,
    val isAdministrator: Boolean = false,
    val saving: Boolean = false,
    val error: FormError? = null,
)

@HiltViewModel
class StaffViewModel @Inject constructor(
    private val repo: StaffRepository,
    private val sessions: SessionManager,
) : ViewModel() {

    val list: StateFlow<StaffListState> =
        runCatching { repo.observeStaff() }.getOrElse { emptyFlow() }
            .map<List<StaffMember>, StaffListState> { StaffListState.Ready(it, sessions.current()?.staffId) }
            .catch { emit(StaffListState.Error("Could not load staff.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initialState())

    private fun initialState(): StaffListState =
        if (runCatching { sessions.require(com.medinest.professional.core.model.Permission.MANAGE_STAFF) }.isSuccess) {
            StaffListState.Loading
        } else {
            StaffListState.Error("You do not have permission to manage staff.")
        }

    private val _form = MutableStateFlow(NewStaffForm())
    val form: StateFlow<NewStaffForm> = _form.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun editForm(t: NewStaffForm.() -> NewStaffForm) = _form.update { it.t().copy(error = null) }
    fun dismissMessage() { _message.value = null }

    fun create() {
        val f = _form.value
        if (f.saving) return
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                repo.createStaff(NewStaff(f.fullName, f.username, f.password, f.role, f.isAdministrator))
                _form.value = NewStaffForm()
                _message.value = "Staff account created."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(saving = false, error = e.toFormError()) }
            }
        }
    }

    fun setActive(member: StaffMember, active: Boolean) = act("Account ${if (active) "activated" else "deactivated"}.") {
        repo.setActive(member.id, active)
    }

    fun resetPassword(member: StaffMember, newPassword: String) = act("Password reset for ${member.fullName}.") {
        repo.resetPassword(member.id, newPassword)
    }

    private fun act(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _message.value = try {
                block(); success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.toFormError().message
            }
        }
    }
}

data class ClinicForm(
    val clinic: Clinic? = null,
    val saving: Boolean = false,
    val error: FormError? = null,
    val saved: Boolean = false,
    val canEdit: Boolean = false,
)

@HiltViewModel
class ClinicViewModel @Inject constructor(
    private val repo: ClinicRepository,
    sessions: SessionManager,
) : ViewModel() {
    private val session = sessions.current()
    private val _form = MutableStateFlow(
        ClinicForm(canEdit = session?.has(com.medinest.professional.core.model.Permission.MANAGE_CLINIC) == true),
    )
    val form: StateFlow<ClinicForm> = _form.asStateFlow()

    init {
        val id = session?.clinicId
        if (id != null) {
            viewModelScope.launch {
                repo.observeClinic(id).collect { c -> _form.update { if (it.clinic == null) it.copy(clinic = c) else it } }
            }
        }
    }

    fun edit(t: Clinic.() -> Clinic) = _form.update { f -> f.copy(clinic = f.clinic?.t(), error = null, saved = false) }

    fun save() {
        val c = _form.value.clinic ?: return
        _form.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                repo.updateClinic(c)
                _form.update { it.copy(saving = false, saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _form.update { it.copy(saving = false, error = e.toFormError()) }
            }
        }
    }
}
