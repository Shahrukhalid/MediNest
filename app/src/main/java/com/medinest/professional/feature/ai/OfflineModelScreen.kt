package com.medinest.professional.feature.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.ai.offline.DeviceCapabilities
import com.medinest.professional.core.ai.offline.DeviceTier
import com.medinest.professional.core.ai.offline.BenchResult
import com.medinest.professional.core.ai.offline.ModelRepository
import com.medinest.professional.core.ai.offline.OnDeviceBenchmark
import com.medinest.professional.core.ai.offline.OnDeviceProvider
import com.medinest.professional.core.data.ByokRepository
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.ai.offline.ModelState
import com.medinest.professional.core.ai.offline.OfflineModel
import com.medinest.professional.core.ai.offline.OfflineModels
import com.medinest.professional.core.ai.offline.ModelStore
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import com.medinest.professional.feature.consultation.DATE_TIME
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class OfflineModelViewModel @Inject constructor(
    private val repo: ModelRepository,
    private val byok: ByokRepository,
    private val onDevice: OnDeviceProvider,
    sessions: SessionManager,
) : ViewModel() {
    val canManage = sessions.current()?.has(Permission.CONFIGURE_AI) == true
    val device: DeviceCapabilities = repo.device()
    val state: StateFlow<ModelState> = repo.state().stateIn(viewModelScope, SharingStarted.Eagerly, ModelState.NotInstalled)
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private fun act(block: suspend () -> Unit) = viewModelScope.launch {
        _error.value = null
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { _error.value = e.toFormError().message }
    }

    fun download(model: OfflineModel, url: String, sha: String, token: String, wifiOnly: Boolean) = act { repo.startDownload(url, sha, token, wifiOnly, model.id) }
    fun cancel() = act { repo.cancel() }
    fun remove() = act { repo.remove() }
    val searchState: StateFlow<ModelState> = repo.state(ModelStore.SEARCH).stateIn(viewModelScope, SharingStarted.Eagerly, ModelState.NotInstalled)
    fun downloadSearch(token: String, wifiOnly: Boolean) = act { repo.startDownload(OfflineModels.EMBEDDER.presetUrl!!, "", token, wifiOnly, OfflineModels.EMBEDDER.id) }
    fun cancelSearch() = act { repo.cancel(ModelStore.SEARCH) }
    fun removeSearch() = act { repo.remove(ModelStore.SEARCH) }
    fun import(model: OfflineModel, uri: Uri, sha: String) = act { repo.importFile(uri, sha, model.id) }

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()
    private val _bench = MutableStateFlow<BenchResult?>(null)
    val bench: StateFlow<BenchResult?> = _bench.asStateFlow()
    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    init { viewModelScope.launch { _active.value = runCatching { byok.activeProviderId() == AiProviders.ON_DEVICE }.getOrDefault(false) } }

    fun use() = act { byok.setActiveProvider(AiProviders.ON_DEVICE); _active.value = true }

    /** Measures this phone with a short non-patient prompt. Nothing is sent anywhere. */
    fun test() = act {
        _testing.value = true
        try { _bench.value = OnDeviceBenchmark.run(onDevice) } finally { _testing.value = false }
    }
}

private fun gb(b: Long) = "%.1f GB".format(b / 1_073_741_824.0)

/** Offline AI: device check per model, model choice (MedGemma or the lighter general model), then install from a direct link or a file on the phone, with checksum verification. */
@Composable
fun OfflineModelScreen(vm: OfflineModelViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val bench by vm.bench.collectAsStateWithLifecycle()
    val testing by vm.testing.collectAsStateWithLifecycle()
    val search by vm.searchState.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    var sha by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var wifiOnly by remember { mutableStateOf(true) }
    val d = vm.device
    var choice by remember { mutableStateOf(d.recommendedModel() ?: OfflineModels.MEDGEMMA) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.import(choice, uri, sha) }
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.ai_offline_title), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.offline_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)

        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                SectionHeading(stringResource(R.string.offline_device))
                Text(stringResource(R.string.offline_device_line, gb(d.totalRamBytes), gb(d.availableRamBytes), gb(d.freeStorageBytes), d.abis.firstOrNull() ?: "?"), style = MediNestTheme.typography.bodySmall)
                OfflineModels.all.forEach { m ->
                    val (label, status) = when (d.tierFor(m)) {
                        DeviceTier.RECOMMENDED -> R.string.offline_fit_ok to ClinicalStatus.Healthy
                        DeviceTier.MINIMUM -> R.string.offline_fit_min to ClinicalStatus.FollowUp
                        DeviceTier.UNSUPPORTED -> R.string.offline_fit_no to ClinicalStatus.Critical
                    }
                    StatusChip(stringResource(label, m.name), status)
                }
                d.recommendedModel()?.let { Text(stringResource(R.string.offline_recommended, it.name), style = MediNestTheme.typography.bodySmall) }
                if (d.tooHot) StatusChip(stringResource(R.string.offline_too_hot), ClinicalStatus.FollowUp)
                Text(stringResource(R.string.offline_benchmark_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }

        error?.let { ErrorState(it) }
        when (val s = st) {
            is ModelState.Installed -> GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                    StatusChip(stringResource(R.string.offline_installed_model, OfflineModels.byId(s.model.id)?.name ?: s.model.id), ClinicalStatus.Healthy)
                    OfflineModels.byId(s.model.id)?.takeIf { !it.medical }?.let { m -> Text(stringResource(R.string.offline_general_warning, m.licence), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.error) }
                    Text(stringResource(R.string.offline_installed_line, gb(s.model.sizeBytes), s.model.source, DATE_TIME.format(Instant.ofEpochMilli(s.model.installedAt))), style = MediNestTheme.typography.bodySmall)
                    Text("SHA-256 ${s.model.sha256.take(16)}…", style = MediNestTheme.typography.labelSmall)
                    if (active) StatusChip(stringResource(R.string.offline_in_use), ClinicalStatus.Healthy)
                    else MediNestButton(stringResource(R.string.offline_use), vm::use, enabled = d.anySupported)
                    MediNestButton(stringResource(if (testing) R.string.offline_testing else R.string.offline_test), vm::test, kind = ButtonKind.Secondary, enabled = !testing && d.anySupported)
                    if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    bench?.let { b -> Text(stringResource(R.string.offline_bench_line, "%.1f".format(b.firstTextMs / 1000.0), "%.1f".format(b.charsPerSecond)), style = MediNestTheme.typography.bodySmall) }
                    Text(stringResource(R.string.offline_not_validated), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    if (vm.canManage) TextButton(onClick = vm::remove) { Text(stringResource(R.string.offline_remove)) }
                }
            }
            is ModelState.Downloading -> GlassPanel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                    Text(stringResource(R.string.offline_downloading, gb(s.done), s.total?.let { gb(it) } ?: "?"), style = MediNestTheme.typography.bodyMedium)
                    val t = s.total
                    if (t != null && t > 0) LinearProgressIndicator(progress = { (s.done.toFloat() / t).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.offline_resume_note), style = MediNestTheme.typography.labelSmall)
                    if (vm.canManage) TextButton(onClick = vm::cancel) { Text(stringResource(R.string.cancel)) }
                }
            }
            ModelState.Verifying -> GlassPanel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.offline_verifying)); LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is ModelState.Failed, ModelState.NotInstalled -> {
                if (s is ModelState.Failed) ErrorState(s.message)
                if (!vm.canManage) Text(stringResource(R.string.offline_admin_only), style = MediNestTheme.typography.bodySmall)
                if (vm.canManage && d.anySupported) GlassPanel(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                        SectionHeading(stringResource(R.string.offline_install))
                        Row(horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                            OfflineModels.all.filter { d.tierFor(it) != DeviceTier.UNSUPPORTED }.forEach { m ->
                                FilterChip(selected = choice == m, onClick = { choice = m }, label = { Text(m.name) })
                            }
                        }
                        Text(stringResource(if (choice.medical) R.string.offline_choice_medical else R.string.offline_general_warning, choice.licence), style = MediNestTheme.typography.labelSmall, color = if (choice.medical) MediNestTheme.scheme.onSurfaceVariant else MediNestTheme.scheme.error)
                        choice.presetUrl?.let { preset -> TextButton(onClick = { url = preset; sha = "" }) { Text(stringResource(R.string.offline_use_preset)) } }
                        com.medinest.professional.core.designsystem.component.GlassTextField(url, { url = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.offline_url)) })
                        Text(stringResource(R.string.offline_url_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        com.medinest.professional.core.designsystem.component.GlassTextField(sha, { sha = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.offline_sha)) })
                        PasswordField(stringResource(R.string.offline_token), token, { token = it })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.offline_wifi_only), Modifier.weight(1f))
                            Switch(wifiOnly, { wifiOnly = it })
                        }
                        Text(stringResource(R.string.offline_license), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                        MediNestButton(stringResource(R.string.offline_download), { vm.download(choice, url, sha, token, wifiOnly); token = "" }, enabled = url.startsWith("https://"))
                        MediNestButton(stringResource(R.string.offline_import), { picker.launch(arrayOf("*/*")) }, kind = ButtonKind.Secondary, enabled = sha.length == 64)
                        Text(stringResource(R.string.offline_import_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
            }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(sp.xs)) {
                SectionHeading(stringResource(R.string.search_model_title))
                Text(stringResource(R.string.search_model_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                when (val q = search) {
                    is ModelState.Installed -> {
                        StatusChip(stringResource(R.string.search_model_on), ClinicalStatus.Healthy)
                        if (vm.canManage) TextButton(onClick = vm::removeSearch) { Text(stringResource(R.string.offline_remove)) }
                    }
                    is ModelState.Downloading -> {
                        Text(stringResource(R.string.offline_downloading, gb(q.done), q.total?.let { gb(it) } ?: "?"), style = MediNestTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (vm.canManage) TextButton(onClick = vm::cancelSearch) { Text(stringResource(R.string.cancel)) }
                    }
                    ModelState.Verifying -> { Text(stringResource(R.string.offline_verifying)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    is ModelState.Failed, ModelState.NotInstalled -> {
                        if (q is ModelState.Failed) ErrorState(q.message)
                        StatusChip(stringResource(R.string.search_model_off), ClinicalStatus.Info)
                        if (vm.canManage && d.tierFor(OfflineModels.EMBEDDER) != DeviceTier.UNSUPPORTED)
                            MediNestButton(stringResource(R.string.search_model_download), { vm.downloadSearch(token, wifiOnly); token = "" }, kind = ButtonKind.Secondary)
                    }
                }
            }
        }
    }
}
