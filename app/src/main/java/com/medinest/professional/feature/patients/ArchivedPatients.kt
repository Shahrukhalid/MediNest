package com.medinest.professional.feature.patients

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.ArchivedPatient
import com.medinest.professional.core.data.PatientManagementRepository
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ArchivedPatientsViewModel @Inject constructor(private val repo: PatientManagementRepository) : ViewModel() {
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    val patients: StateFlow<List<ArchivedPatient>?> = repo.observeArchived()
        .catch { _error.value = it.toFormError().message; emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun restore(id: String) = viewModelScope.launch {
        try { repo.setArchived(id, false) } catch (e: CancellationException) { throw e } catch (e: Exception) { _error.value = e.toFormError().message }
    }
}

@Composable
fun ArchivedPatientsScreen(vm: ArchivedPatientsViewModel = hiltViewModel()) {
    val list by vm.patients.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        Text(stringResource(R.string.archived_patients), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.archived_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        error?.let { ErrorState(it) }
        val l = list
        if (l != null && l.isEmpty()) EmptyState(stringResource(R.string.archived_none), stringResource(R.string.archived_explain))
        l?.forEach { p ->
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.fullName, style = MediNestTheme.typography.titleSmall)
                        Text(p.displayId, style = MediNestTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { vm.restore(p.id) }) { Text(stringResource(R.string.unarchive)) }
                }
            }
        }
    }
}
