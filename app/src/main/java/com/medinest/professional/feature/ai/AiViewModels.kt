package com.medinest.professional.feature.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.medinest.professional.core.data.AiRepository
import com.medinest.professional.core.data.AiSettingsRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.model.AiAnalysis
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiMessage
import com.medinest.professional.core.model.AiModel
import com.medinest.professional.core.model.AiSettings
import com.medinest.professional.core.model.ContextCategory
import com.medinest.professional.core.model.DateRange
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientContext
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.QuickAction
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

private fun Throwable.userMessage(): String = when (this) {
    is AiError -> message ?: "AI error"
    else -> toFormError().message
}

@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val settingsRepo: AiSettingsRepository,
    private val ai: AiRepository,
    sessions: SessionManager,
) : ViewModel() {
    val canConfigure = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val settings: StateFlow<AiSettings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AiSettings())
    val usage: StateFlow<Pair<Long, Long>> = runCatching { ai.observeUsage() }.getOrElse { flowOf(0L to 0L) }
        .catch { emit(0L to 0L) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L to 0L)

    private val _models = MutableStateFlow<List<AiModel>>(emptyList())
    val models: StateFlow<List<AiModel>> = _models.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun loadModels() = viewModelScope.launch {
        _message.value = try {
            _models.value = ai.models(); if (_models.value.isEmpty()) "The proxy returned no models (check ALLOWED_MODELS / FREE_MODELS_ONLY)." else null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { e.userMessage() }
    }

    fun save(enabled: Boolean, url: String, model: String, fallbacks: List<String>, token: String) = viewModelScope.launch {
        _message.value = try { settingsRepo.save(enabled, url, model, fallbacks, token); "Saved" } catch (e: CancellationException) { throw e } catch (e: Exception) { e.userMessage() }
    }

    fun clearToken() = viewModelScope.launch {
        _message.value = try { settingsRepo.clearToken(); "Token removed and AI disabled" } catch (e: CancellationException) { throw e } catch (e: Exception) { e.userMessage() }
    }
}

data class ChatState(
    val conversationId: String? = null,
    val streaming: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val categories: Set<ContextCategory> = setOf(ContextCategory.DEMOGRAPHICS, ContextCategory.ALLERGIES, ContextCategory.CONDITIONS, ContextCategory.MEDICATIONS),
    val preview: PatientContext? = null,
    val info: String? = null,
    /** Days back from today to include; null means no period limit. */
    val rangeDays: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val ai: AiRepository,
    private val patients: PatientRepository,
    sessions: SessionManager,
    savedState: SavedStateHandle,
    private val byok: com.medinest.professional.core.data.ByokRepository,
) : ViewModel() {
    /** True when the active provider runs on this device, false when it sends data off device, null if unknown. */
    val onDevice: StateFlow<Boolean?> = kotlinx.coroutines.flow.flow {
        val id = byok.activeProviderId()
        emit(byok.providers().firstOrNull { it.id == id }?.let { !it.sendsDataOffDevice })
    }.catch { emit(null) }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), null)

    /** True when the selected AI provider isn't enabled and configured yet, so the screen offers the one-step setup. */
    private val _setupNeeded = kotlinx.coroutines.flow.MutableStateFlow(false)
    val setupNeeded: StateFlow<Boolean> = _setupNeeded

    /** Re-checked whenever the screen resumes, so returning from setup clears the card. */
    fun recheckSetup() = viewModelScope.launch {
        _setupNeeded.value = runCatching {
            val id = byok.activeProviderId()
            byok.providers().firstOrNull { it.id == id }?.let { !(it.configured && it.enabled) } ?: true
        }.getOrDefault(true)
    }

    val patientId: String? = savedState.get<String>("patientId")?.takeIf { it.isNotBlank() }
    val canUse = sessions.current()?.has(Permission.USE_AI) == true
    val canReview = sessions.current()?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val doctorName: String? = sessions.current()?.displayName

    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()
    private val _patient = MutableStateFlow<Patient?>(null)
    val patient: StateFlow<Patient?> = _patient.asStateFlow()

    val messages: StateFlow<List<AiMessage>> = _state.flatMapLatest { st -> st.conversationId?.let { ai.observeMessages(it) } ?: flowOf(emptyList()) }
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val consent: StateFlow<Boolean?> = (patientId?.let { ai.observeConsent(it) } ?: flowOf(null))
        .catch { emit(null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val drafts: StateFlow<List<AiAnalysis>> = (patientId?.let { ai.observeAnalyses(it) } ?: flowOf(emptyList()))
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var job: Job? = null
    private val _recipient = MutableStateFlow("")
    /** Named recipient shown in the consent dialog, so consent is given for a specific provider. */
    val recipient: StateFlow<String> = _recipient.asStateFlow()

    init {
        patientId?.let { id -> viewModelScope.launch { runCatching { _patient.value = patients.observePatient(id).first() } } }
        viewModelScope.launch { _recipient.value = runCatching { ai.recipientDescription() }.getOrDefault("") }
        // Opened from MediNest Assist with a suggestion: run it once, but only after sharing consent is on record.
        val start = savedState.get<String>("action")?.let { n -> QuickAction.entries.firstOrNull { it.name == n } }
        if (start != null && savedState.get<Boolean>("actionDone") != true) viewModelScope.launch {
            savedState["actionDone"] = true
            val ok = patientId == null || kotlinx.coroutines.withTimeoutOrNull(3000) { consent.first { it != null } } == true
            if (ok) quick(start) else _state.update { it.copy(info = "Record the patient's AI-sharing consent, then tap the suggestion again.") }
        }
    }

    fun toggle(c: ContextCategory) = _state.update { it.copy(categories = if (c in it.categories) it.categories - c else it.categories + c, preview = null) }
    fun setRange(days: Int?) = _state.update { it.copy(rangeDays = days, preview = null) }
    private fun range(): DateRange? = _state.value.rangeDays?.let { d -> LocalDate.now().let { DateRange(it.minusDays(d.toLong()), it) } }

    fun dismiss() = _state.update { it.copy(error = null, info = null, preview = null) }

    fun preview() = viewModelScope.launch {
        val pid = patientId ?: return@launch
        try { _state.update { it.copy(preview = ai.buildContext(pid, it.categories, range())) } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
    }

    fun recordConsent(granted: Boolean, notes: String) = viewModelScope.launch {
        val pid = patientId ?: return@launch
        try { ai.recordConsent(pid, granted, notes) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
    }

    fun quick(a: QuickAction, extra: String = "") {
        if (a == QuickAction.PERIOD && _state.value.rangeDays == null) { _state.update { it.copy(info = "Choose a period first") }; return }
        send(a.prompt + extra)
    }

    fun send(text: String) {
        if (_state.value.busy || text.isBlank()) return
        job = viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, streaming = "") }
            try {
                val conv = _state.value.conversationId ?: ai.startConversation(patientId, text.take(60)).also { id -> _state.update { it.copy(conversationId = id) } }
                ai.send(conv, text, if (patientId != null) _state.value.categories else emptySet(), if (patientId != null) range() else null).collect { ev ->
                    if (ev is AiEvent.Delta) _state.update { it.copy(streaming = it.streaming + ev.text) }
                }
                _state.update { it.copy(busy = false, streaming = "") }
            } catch (e: CancellationException) {
                _state.update { it.copy(busy = false, streaming = "", info = "Stopped. The partial answer was not saved.") }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, streaming = "", error = e.userMessage()) }
            }
        }
    }

    fun stop() { job?.cancel() }

    fun saveDraft(messageId: String) = viewModelScope.launch {
        try { ai.saveAsDraft(messageId, "assistant_answer"); _state.update { it.copy(info = "Saved as an AI draft awaiting clinician review") } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
    }

    fun review(id: String, approve: Boolean) = viewModelScope.launch {
        try { ai.review(id, approve) } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(error = e.userMessage()) } }
    }
}
