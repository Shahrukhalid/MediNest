package com.medinest.professional.core.ai.offline

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.InputData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Turns text into vectors on this phone. Abstracted so search can be tested without native code. */
interface Embedder {
    /** Id of the installed embedding model, or null when none is installed (keyword search is used instead). */
    fun installedModelId(): String?
    /** Vectors for [texts]; [query] selects the search-query prompt instead of the document prompt. */
    suspend fun embed(texts: List<String>, query: Boolean): List<FloatArray>
}

/** EmbeddingGemma 2 on LiteRT-LM. The prompts follow Google's recommended task prefixes for retrieval. */
@Singleton
class LiteRtEmbedder @Inject constructor(private val models: ModelRepository) : Embedder {
    private val lock = Mutex()
    @Volatile private var engine: EmbeddingEngine? = null
    @Volatile private var path: String? = null

    init { models.embedderUnload = { synchronized(this) { runCatching { engine?.close() }; engine = null; path = null } } }

    override fun installedModelId(): String? = models.searchStore.installed()?.id

    private suspend fun ready(): EmbeddingEngine = lock.withLock {
        val file = models.searchStore.modelFile
        engine?.takeIf { path == file.path }?.let { return it }
        withContext(Dispatchers.IO) {
            val e = EmbeddingEngine(EmbeddingEngineConfig(modelPath = file.path, backend = Backend.CPU(), cacheDir = models.cacheDir().path))
            e.initialize()
            engine = e; path = file.path
            e
        }
    }

    override suspend fun embed(texts: List<String>, query: Boolean): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val e = ready()
        val prefix = if (query) PREFIX_QUERY else PREFIX_DOCUMENT
        return withContext(Dispatchers.Default) {
            e.computeEmbeddingBatchAsync(texts.map { listOf(InputData.Text(prefix + it.trim())) }).map { it.embedding }
        }
    }

    companion object {
        const val PREFIX_DOCUMENT = "task: search result | text: "
        const val PREFIX_QUERY = "task: search query | text: "
    }
}
