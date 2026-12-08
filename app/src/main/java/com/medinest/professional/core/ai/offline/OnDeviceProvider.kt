package com.medinest.professional.core.ai.offline

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.medinest.professional.core.ai.AiModelInfo
import com.medinest.professional.core.ai.AiProvider
import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.ai.CredentialCheck
import com.medinest.professional.core.ai.ModelCapabilities
import com.medinest.professional.core.ai.ProviderStatus
import com.medinest.professional.core.model.AiError
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiProviders
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A loaded on-device language model. Abstracted so the provider can be tested without native code. */
interface LlmRuntime {
    /** Loads [model] if it is not already loaded. Returns the backend that worked ("GPU" or "CPU"). */
    suspend fun load(model: File, cacheDir: File): String
    /** Streams text pieces for the last user turn, with earlier turns as history. [maxTokens] is advisory (not supported by every runtime version). */
    fun generate(system: String?, history: List<ChatTurn>, prompt: String, maxTokens: Int?): Flow<String>
    fun loadedPath(): String?
    suspend fun unload()
}

/** LiteRT-LM engine. Tries the GPU first and falls back to the CPU; one engine stays loaded until removed. */
@Singleton
class LiteRtLmRuntime @Inject constructor() : LlmRuntime {
    private val lock = Mutex()
    @Volatile private var engine: Engine? = null
    @Volatile private var path: String? = null
    @Volatile private var backend: String = "CPU"

    override suspend fun load(model: File, cacheDir: File): String = lock.withLock {
        if (engine != null && path == model.path) return backend
        unloadLocked()
        withContext(Dispatchers.IO) {
            var last: Throwable? = null
            for ((name, b) in listOf("GPU" to Backend.GPU(), "CPU" to Backend.CPU())) {
                val e = Engine(EngineConfig(modelPath = model.path, backend = b, cacheDir = cacheDir.path))
                try {
                    e.initialize(); engine = e; path = model.path; backend = name
                    return@withContext name
                } catch (t: Throwable) {
                    // A failed GPU start still holds native resources: release them before trying the CPU.
                    runCatching { e.close() }
                    last = t
                }
            }
            throw AiError.ModelUnavailable("offline model (${last?.javaClass?.simpleName ?: "load failed"})")
        }
    }

    /**
     * One lock guards load, generate and unload, so the engine is never closed while an answer is being written
     * (unloading waits for the answer to finish or be cancelled).
     */
    override fun generate(system: String?, history: List<ChatTurn>, prompt: String, maxTokens: Int?): Flow<String> = flow { lock.withLock {
        val e = engine ?: throw AiError.ModelUnavailable("offline model")
        val config = ConversationConfig(
            systemInstruction = system?.let { Contents.of(it) },
            initialMessages = history.map { if (it.role == AiRole.ASSISTANT) Message.model(it.content) else Message.user(it.content) },
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.3),
        )
        val conversation = e.createConversation(config)
        try {
            conversation.sendMessageAsync(prompt).collect { emit(it.toString()) }
        } finally {
            runCatching { if (conversation.isAlive) conversation.cancelProcess() }
            runCatching { conversation.close() }
        }
    } }.flowOn(Dispatchers.Default)

    override fun loadedPath(): String? = path

    override suspend fun unload() { lock.withLock { unloadLocked() } }

    private fun unloadLocked() {
        runCatching { engine?.close() }
        engine = null; path = null
    }
}

/**
 * Mode A: the installed offline model (MedGemma, or the lighter general model) running on this phone. Nothing leaves the device. Available only after an administrator installed
 * and verified the model (Phase G part 1) on a supported phone.
 */
@Singleton
class OnDeviceProvider @Inject constructor(
    private val models: ModelRepository,
    private val runtime: LlmRuntime,
) : AiProvider {
    override val id = AiProviders.ON_DEVICE
    override val displayName = "On this phone (offline)"
    override val sendsDataOffDevice = false

    private fun installedSpec(): Pair<InstalledModel, OfflineModel>? =
        models.store.installed()?.let { i -> (OfflineModels.byId(i.id) ?: OfflineModels.MEDGEMMA).let { i to it } }

    override suspend fun status(): ProviderStatus {
        val device = models.device()
        val (_, spec) = installedSpec() ?: return if (device.anySupported) ProviderStatus(configured = false, enabled = true, detail = "Model not installed")
            else ProviderStatus(configured = false, enabled = false, detail = "This phone cannot run an offline model")
        val tier = device.tierFor(spec)
        return when (tier) {
            DeviceTier.UNSUPPORTED -> ProviderStatus(configured = true, enabled = false, detail = "This phone cannot run ${spec.name}")
            DeviceTier.MINIMUM -> ProviderStatus(true, true, "${spec.name} · may be slow on this phone")
            DeviceTier.RECOMMENDED -> ProviderStatus(true, true, "${spec.name} · runs offline")
        }
    }

    override suspend fun validateCredentials() = CredentialCheck(models.store.installed() != null, "No key needed; runs on this phone")

    override suspend fun models(): List<AiModelInfo> = listOfNotNull(installedSpec()?.second).map {
        AiModelInfo(it.id, it.name, id, free = true, ModelCapabilities(images = false, audio = false, tools = false, structuredOutput = false, streaming = true))
    }

    override suspend fun modelChain(): List<String> = listOf(installedSpec()?.second?.id ?: OfflineModels.MEDGEMMA.id)

    override suspend fun recipientDescription(): String = "No one: processed only on this phone"

    override fun stream(request: AiRequest): Flow<AiEvent> = flow {
        val (installed, spec) = installedSpec() ?: throw AiError.NotConfigured()
        val device = models.device()
        if (device.tierFor(spec) == DeviceTier.UNSUPPORTED) throw AiError.Disabled()
        if (device.tooHot) throw AiError.RateLimited(null)
        runtime.load(models.store.modelFile, models.cacheDir())
        val system = request.messages.filter { it.role == AiRole.SYSTEM }.joinToString("\n\n") { it.content }.ifBlank { null }
        val chat = request.messages.filter { it.role != AiRole.SYSTEM }
        val last = chat.lastOrNull { it.role == AiRole.USER } ?: throw AiError.ModelUnavailable(installed.id)
        val history = chat.subList(0, chat.lastIndexOf(last))
        runtime.generate(system, history, last.content, request.maxTokens).collect { piece ->
            if (piece.isNotEmpty()) emit(AiEvent.Delta(piece))
        }
        emit(AiEvent.Done(installed.id, null))
    }
}
