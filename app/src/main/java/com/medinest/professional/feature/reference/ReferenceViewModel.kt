package com.medinest.professional.feature.reference

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.ReferenceRepository
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.DrugConcept
import com.medinest.professional.core.model.DrugLabel
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ReferenceError
import com.medinest.professional.core.model.RegionSettings
import com.medinest.professional.core.model.Retrieved
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReferenceUi(
    val busy: Boolean = false,
    val results: Retrieved<List<DrugConcept>>? = null,
    val selected: DrugConcept? = null,
    val label: Retrieved<DrugLabel?>? = null,
    val error: String? = null,
    val info: String? = null,
)

@HiltViewModel
class ReferenceViewModel @Inject constructor(
    private val repo: ReferenceRepository,
    sessions: SessionManager,
) : ViewModel() {
    val canConfigure = sessions.current()?.has(Permission.MANAGE_CLINIC) == true
    val settings: StateFlow<RegionSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, RegionSettings())
    private val _ui = MutableStateFlow(ReferenceUi())
    val ui: StateFlow<ReferenceUi> = _ui.asStateFlow()

    private fun msg(e: Exception) = (e as? ReferenceError)?.message ?: e.toFormError().message

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        _ui.update { it.copy(busy = true, error = null, info = null) }
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { _ui.update { it.copy(error = msg(e)) } }
        _ui.update { it.copy(busy = false) }
    }

    fun search(name: String) = run {
        val r = repo.searchDrugs(name)
        _ui.update { it.copy(results = r, selected = null, label = null) }
    }

    fun open(c: DrugConcept) = run {
        _ui.update { it.copy(selected = c, label = null) }
        val l = repo.label(c.rxcui)
        _ui.update { it.copy(label = l) }
    }

    fun back() = _ui.update { it.copy(selected = null, label = null) }

    fun save(country: String, enabled: Boolean) = run {
        repo.saveSettings(country, enabled)
        _ui.update { it.copy(info = "Saved") }
    }

    fun clearCache() = run {
        repo.clearCache()
        _ui.update { it.copy(info = "Saved reference copies removed") }
    }
}
