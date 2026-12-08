package com.medinest.professional.feature.ai

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.AiGeneratedBadge
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ContextCategory
import com.medinest.professional.core.model.QuickAction
import com.medinest.professional.feature.consultation.DATE_TIME

@Composable
fun AiSettingsScreen(vm: AiSettingsViewModel = hiltViewModel()) {
    val st by vm.settings.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    var enabled by remember(st) { mutableStateOf(st.enabled) }
    var url by remember(st) { mutableStateOf(st.baseUrl) }
    var model by remember(st) { mutableStateOf(st.model) }
    var fallbacks by remember(st) { mutableStateOf(st.fallbackModels.toSet()) }
    var token by remember { mutableStateOf("") }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.ai_settings), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.ai_privacy_summary), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        if (!vm.canConfigure) ErrorState(stringResource(R.string.ai_admin_only))
        if (vm.canConfigure) SectionHeading(stringResource(R.string.ai_gateway_admin))
        if (vm.canConfigure) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.ai_enable), Modifier.weight(1f), style = MediNestTheme.typography.titleSmall)
                    Switch(enabled, { enabled = it })
                }
                FormField(stringResource(R.string.ai_proxy_url), url, { url = it })
                PasswordField(stringResource(if (st.hasToken) R.string.ai_token_replace else R.string.ai_token), token, { token = it })
                if (st.hasToken) TextButton(onClick = vm::clearToken) { Text(stringResource(R.string.ai_token_clear)) }
                MediNestButton(stringResource(R.string.ai_load_models), { vm.loadModels() }, kind = ButtonKind.Secondary)
                if (models.isNotEmpty()) {
                    Text(stringResource(R.string.ai_default_model), style = MediNestTheme.clinicalType.fieldLabel)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        models.forEach { m -> FilterChip(model == m.id, { model = m.id }, { Text(m.name + if (m.free) " · free" else "") }) }
                    }
                    Text(stringResource(R.string.ai_fallbacks), style = MediNestTheme.clinicalType.fieldLabel)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        models.filter { it.id != model }.forEach { m -> FilterChip(m.id in fallbacks, { fallbacks = if (m.id in fallbacks) fallbacks - m.id else fallbacks + m.id }, { Text(m.name) }) }
                    }
                } else if (model.isNotBlank()) Text(stringResource(R.string.ai_current_model, model), style = MediNestTheme.typography.bodySmall)
                Text(stringResource(R.string.ai_model_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
        message?.let { StatusChip(it, if (it == "Saved") ClinicalStatus.Healthy else ClinicalStatus.Info) }
        MediNestButton(stringResource(R.string.save), { vm.save(enabled, url, model, fallbacks.toList(), token); token = "" }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.ai_usage, usage.first, usage.second), style = MediNestTheme.typography.bodySmall)
        CopilotSettingsSection()
        }
    }
}

@Composable
private fun TypingIndicator() {
    if (MediNestTheme.reducedMotion) {
        Text("…")
    } else {
        val t = rememberInfiniteTransition(label = "typing")
        val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "dots")
        Text("● ● ●", Modifier.alpha(a), color = MediNestTheme.colors.aiGenerated)
    }
}

@Composable
fun AssistantScreen(
    openAiSettings: () -> Unit = {},
    openOffline: () -> Unit = {},
    vm: AssistantViewModel = hiltViewModel(),
) {
    val setupNeeded by vm.setupNeeded.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.recheckSetup() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val st by vm.state.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val consent by vm.consent.collectAsStateWithLifecycle()
    val patient by vm.patient.collectAsStateWithLifecycle()
    val drafts by vm.drafts.collectAsStateWithLifecycle()
        var input by remember { mutableStateOf("") }
    var consentDialog by remember { mutableStateOf(false) }
    var voiceDialog by remember { mutableStateOf(false) }
    var rxOcrDialog by remember { mutableStateOf(false) }
    val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val spoken = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            input = "Convert this dictated clinical note into a structured SOAP draft for clinician review:\n\n$spoken"
        }
    }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        val mood = when { !st.busy -> AssistMood.READY; st.streaming.isEmpty() -> AssistMood.THINKING; else -> AssistMood.RESPONDING }
        AssistPresence(
            greeting = vm.doctorName?.let { stringResource(R.string.assist_hello_name, it) } ?: stringResource(R.string.assist_hello),
            subtitle = patient?.let { stringResource(R.string.assist_with_patient, it.fullName) } ?: stringResource(R.string.assist_help),
            mood = mood,
        )
        if (!vm.canUse) ErrorState(stringResource(R.string.ai_no_permission))
        if (vm.canUse) {
        // Patient sharing controls appear only when the assistant was opened from a patient; general chat stays clean.
        if (vm.patientId != null) GlassPanel(Modifier.fillMaxWidth()) {
            run {
                Text(patient?.let { "${it.fullName} · ${it.displayId}" } ?: "…", style = MediNestTheme.typography.titleSmall)
                Text(stringResource(R.string.ai_identifiers_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = sp.xs)) {
                    StatusChip(
                        stringResource(when (consent) { true -> R.string.ai_consent_yes; false -> R.string.ai_consent_withdrawn; null -> R.string.ai_consent_none }),
                        if (consent == true) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
                    )
                    TextButton(onClick = { consentDialog = true }) { Text(stringResource(R.string.ai_record_consent)) }
                }
                Text(stringResource(R.string.ai_share_categories), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ContextCategory.entries.forEach { c -> FilterChip(c in st.categories, { vm.toggle(c) }, { Text(c.label) }) }
                }
                Text(stringResource(R.string.ai_period), style = MediNestTheme.clinicalType.fieldLabel)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(null to R.string.ai_period_all, 30 to R.string.ai_period_30, 90 to R.string.ai_period_90, 365 to R.string.ai_period_365).forEach { (d, label) ->
                        FilterChip(st.rangeDays == d, { vm.setRange(d) }, { Text(stringResource(label)) })
                    }
                }
                TextButton(onClick = vm::preview) { Text(stringResource(R.string.ai_preview)) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            androidx.compose.material3.SuggestionChip(
                onClick = {
                    val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    runCatching { voiceLauncher.launch(intent) }.onFailure { voiceDialog = true }
                },
                label = { Text(stringResource(R.string.ai_voice_soap)) },
                enabled = !st.busy,
            )
            androidx.compose.material3.SuggestionChip(
                onClick = { rxOcrDialog = true },
                label = { Text(stringResource(R.string.ai_rx_ocr_parse)) },
                enabled = !st.busy,
            )
            QuickAction.entries.filter { vm.patientId != null || !it.needsPatient }.forEach { a ->
                androidx.compose.material3.SuggestionChip(
                    onClick = { if (a == QuickAction.TERM) input = a.prompt else vm.quick(a) }, label = { Text(a.label) }, enabled = !st.busy,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                    icon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Star, null, Modifier.padding(0.dp), tint = MediNestTheme.colors.aiGenerated) },
                )
            }
        }

        messages.forEach { m ->
            NeuCard(Modifier.fillMaxWidth()) {
                if (m.role == AiRole.ASSISTANT) {
                    // Assistant replies are labelled with its name, like "You" on the user's messages; the model, token
                    // and cost details stay in AI settings (usage) rather than on every message.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.assist_name), style = MediNestTheme.typography.labelLarge, color = MediNestTheme.colors.aiGenerated)
                        AiGeneratedBadge()
                    }
                    Text(m.content, style = MediNestTheme.clinicalType.document, modifier = Modifier.padding(top = 6.dp))
                    Text(DATE_TIME.format(m.createdAt), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    if (m.sources.isNotEmpty()) {
                        var open by remember(m.id) { mutableStateOf(false) }
                        TextButton(onClick = { open = !open }) { Text(stringResource(R.string.ai_sources, m.sources.size)) }
                        if (open) m.sources.forEach { s -> Text("• ${s.kind}: ${s.description}${s.date?.let { " ($it)" } ?: ""}", style = MediNestTheme.typography.labelSmall) }
                    }
                    if (vm.patientId != null) TextButton(onClick = { vm.saveDraft(m.id) }) { Text(stringResource(R.string.ai_save_draft)) }
                } else {
                    Text(stringResource(R.string.ai_you), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.primary)
                    Text(m.content, style = MediNestTheme.typography.bodyMedium)
                }
            }
        }
        if (st.busy) NeuCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.medinest.professional.core.designsystem.component.AiOrb(com.medinest.professional.core.designsystem.component.OrbState.Working, size = 28.dp)
                AiGeneratedBadge(Modifier.padding(start = 8.dp))
            }
            if (st.streaming.isEmpty()) TypingIndicator() else Text(st.streaming, style = MediNestTheme.clinicalType.document)
            TextButton(onClick = vm::stop) { Text(stringResource(R.string.ai_stop)) }
        }
        if (setupNeeded) AiSetupCard(openOffline, openAiSettings)
        st.error?.takeUnless { setupNeeded }?.let { ErrorState(it) }
        st.info?.let { StatusChip(it, ClinicalStatus.Info) }
        // Enter sends (keyboard Send key, or Enter on a hardware keyboard); Shift+Enter adds a new line.
        fun submit() { if (!st.busy && input.isNotBlank()) { vm.send(input.trim()); input = "" } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.medinest.professional.core.designsystem.component.GlassTextField(
                input, { input = it },
                Modifier.weight(1f).onPreviewKeyEvent { e ->
                    val enter = e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                    if (enter && !e.isShiftPressed) {
                        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) submit()
                        true
                    } else false
                },
                placeholder = { Text(stringResource(R.string.ai_ask)) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { submit() }),
                maxLines = 5,
            )
            androidx.compose.material3.FilledIconButton(
                onClick = { submit() }, enabled = !st.busy && input.isNotBlank(),
                modifier = Modifier.padding(start = 8.dp).size(52.dp),
            ) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Send, stringResource(R.string.ai_send)) }
        }
        Text(stringResource(R.string.ai_disclaimer), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)

        if (vm.patientId != null && drafts.isNotEmpty()) {
            SectionHeading(stringResource(R.string.ai_drafts))
            drafts.forEach { d -> AiAnalysisCard(d, vm.canReview, { vm.review(d.id, it) }) }
        }
        }
    }

    st.preview?.let { p ->
        GlassAlertDialog(
            onDismissRequest = vm::dismiss,
            title = { Text(stringResource(R.string.ai_preview)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(p.text.ifBlank { stringResource(R.string.ai_nothing_selected) }, style = MediNestTheme.typography.bodySmall,
                        modifier = Modifier.background(MediNestTheme.scheme.surfaceVariant).padding(8.dp))
                    Text(stringResource(R.string.ai_sources, p.sources.size), style = MediNestTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = vm::dismiss) { Text(stringResource(R.string.ok)) } },
        )
    }
    if (voiceDialog) {
        var dictated by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { voiceDialog = false },
            title = { Text(stringResource(R.string.ai_voice_soap)) },
            text = { FormField("Dictated or pasted consultation note", dictated, { dictated = it }) },
            confirmButton = {
                TextButton(
                    enabled = dictated.isNotBlank(),
                    onClick = {
                        input = "Convert this dictated clinical note into a structured SOAP draft (Subjective, Objective, Assessment, Plan) for clinician review:\n\n$dictated"
                        voiceDialog = false
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { voiceDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (rxOcrDialog) {
        var rawRx by remember { mutableStateOf("") }
        val parsed = remember(rawRx) { com.medinest.professional.core.model.PrescriptionOcrParser.parse(rawRx) }
        GlassAlertDialog(
            onDismissRequest = { rxOcrDialog = false },
            title = { Text(stringResource(R.string.ai_rx_ocr_parse)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField("Paste OCR text from scanned prescription", rawRx, { rawRx = it })
                    parsed.forEach { c ->
                        Text("• ${c.medicineName} ${c.strength.orEmpty()} (${c.frequencyCue.orEmpty()})", style = MediNestTheme.typography.bodySmall)
                        Text(c.provenance, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed.isNotEmpty() || rawRx.isNotBlank(),
                    onClick = {
                        val summary = if (parsed.isNotEmpty()) parsed.joinToString("\n") { "- ${it.medicineName} ${it.strength.orEmpty()} (${it.frequencyCue.orEmpty()})" } else rawRx
                        input = "Review these OCR-extracted prescription draft lines for completeness and clinician verification (do not prescribe):\n\n$summary"
                        rxOcrDialog = false
                    },
                ) { Text(stringResource(R.string.ai_send)) }
            },
            dismissButton = { TextButton(onClick = { rxOcrDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (consentDialog) {
        var notes by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { consentDialog = false },
            title = { Text(stringResource(R.string.ai_record_consent)) },
            text = {
                Column {
                    Text(stringResource(R.string.ai_consent_body))
                    val recipient by vm.recipient.collectAsStateWithLifecycle()
                    Text(stringResource(R.string.ai_consent_recipient, recipient), style = MediNestTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    Text(stringResource(R.string.ai_consent_scope_note), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    FormField(stringResource(R.string.field_notes), notes, { notes = it })
                }
            },
            confirmButton = { TextButton(onClick = { vm.recordConsent(true, notes); consentDialog = false }) { Text(stringResource(R.string.ai_consent_given)) } },
            dismissButton = { TextButton(onClick = { vm.recordConsent(false, notes); consentDialog = false }) { Text(stringResource(R.string.ai_consent_refused)) } },
        )
    }
}

/** Assistant hero: a living orb on Deep Navy lit by the AI Glow, with the real provider mode as a live pill. */
@Composable
private fun AssistantHeader(name: String?, working: Boolean, onDevice: Boolean?) {
    Column(
        Modifier.fillMaxWidth().clip(MediNestTheme.shapes.large)
            // The assistant's violet identity: deep indigo with a violet glow behind the orb.
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF3B2A8A), androidx.compose.ui.graphics.Color(0xFF16123A))))
            .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0xFF8B5CF6).copy(alpha = 0.45f), androidx.compose.ui.graphics.Color.Transparent)))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (onDevice != null) com.medinest.professional.core.designsystem.component.LivePill(
            stringResource(if (onDevice) R.string.ai_mode_offline else R.string.ai_mode_online),
            if (onDevice) MediNestTheme.colors.success else MediNestTheme.colors.warning,
            Modifier.align(Alignment.End).padding(bottom = 8.dp),
        )
        com.medinest.professional.core.designsystem.component.AiOrb(
            if (working) com.medinest.professional.core.designsystem.component.OrbState.Working else com.medinest.professional.core.designsystem.component.OrbState.Idle, size = 88.dp,
        )
        Column(
            Modifier.padding(top = 14.dp).fillMaxWidth().clip(MediNestTheme.shapes.medium)
                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f))
                .border(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f), MediNestTheme.shapes.medium).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.ai_hello, name?.substringBefore(' ')?.let { if (it.equals("Dr", true) || it.equals("Dr.", true)) name else it } ?: ""), style = MediNestTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color.White)
            Text(stringResource(R.string.ai_how_help), style = MediNestTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f))
        }
    }
}

/**
 * One-step AI setup, shown instead of a dead-end "AI is off" message: run a private model on this phone, or connect
 * a key for Gemini, OpenAI, Claude or OpenRouter. Patient names, IDs and contact details are never sent either way.
 */
@Composable
private fun AiSetupCard(openOffline: () -> Unit, openAiSettings: () -> Unit) {
    val white = androidx.compose.ui.graphics.Color.White
    com.medinest.professional.core.designsystem.component.GlassPanel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.ai_setup_title), style = MediNestTheme.typography.titleMedium)
        Text(stringResource(R.string.ai_setup_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(com.medinest.professional.core.designsystem.theme.BrandGradients.Hero), shape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = openOffline).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ai_setup_device), style = MediNestTheme.typography.titleSmall, color = white)
                Text(stringResource(R.string.ai_setup_device_sub), style = MediNestTheme.typography.bodySmall, color = white.copy(alpha = 0.85f))
            }
            Text(stringResource(R.string.ai_setup_recommended), style = MediNestTheme.typography.labelSmall, color = white,
                modifier = Modifier.background(white.copy(alpha = 0.2f), androidx.compose.foundation.shape.CircleShape).padding(horizontal = 8.dp, vertical = 4.dp))
        }
        com.medinest.professional.core.designsystem.component.NeuCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            val uri = androidx.compose.ui.platform.LocalUriHandler.current
            Text(stringResource(R.string.ai_setup_free), style = MediNestTheme.typography.titleSmall)
            Text(stringResource(R.string.ai_setup_free_sub), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                com.medinest.professional.core.designsystem.component.MediNestButton(stringResource(R.string.ai_setup_free_gemini), { uri.openUri("https://aistudio.google.com/apikey") },
                    kind = com.medinest.professional.core.designsystem.component.ButtonKind.Secondary)
                com.medinest.professional.core.designsystem.component.MediNestButton(stringResource(R.string.ai_setup_free_openrouter), { uri.openUri("https://openrouter.ai/settings/keys") },
                    kind = com.medinest.professional.core.designsystem.component.ButtonKind.Secondary)
            }
            androidx.compose.material3.TextButton(onClick = openAiSettings) { Text(stringResource(R.string.ai_setup_free_paste)) }
        }
        com.medinest.professional.core.designsystem.component.NeuCard(Modifier.fillMaxWidth().padding(top = 10.dp), onClick = openAiSettings) {
            Text(stringResource(R.string.ai_setup_key), style = MediNestTheme.typography.titleSmall)
            Text(stringResource(R.string.ai_setup_key_sub), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        }
    }
}
