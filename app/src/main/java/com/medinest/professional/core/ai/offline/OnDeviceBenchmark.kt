package com.medinest.professional.core.ai.offline

import com.medinest.professional.core.ai.AiProvider
import com.medinest.professional.core.ai.AiRequest
import com.medinest.professional.core.model.AiEvent
import com.medinest.professional.core.model.AiRole
import com.medinest.professional.core.model.ChatTurn

/**
 * Real measurement on this phone. [firstTextMs] includes loading the model the first time (later runs are faster);
 * [charsPerSecond] is measured after the first text arrived.
 */
data class BenchResult(val firstTextMs: Long, val generationMs: Long, val chars: Int) {
    val charsPerSecond: Double get() = if (generationMs <= 0) 0.0 else chars * 1000.0 / generationMs
}

object OnDeviceBenchmark {
    /** Fixed, non-patient prompt so results are comparable between phones. */
    const val PROMPT = "In two sentences, explain what a normal resting heart rate range is for adults."

    suspend fun run(provider: AiProvider, now: () -> Long = System::currentTimeMillis): BenchResult {
        val start = now()
        var first: Long? = null
        var chars = 0
        provider.stream(AiRequest(provider.modelChain().first(), listOf(ChatTurn(AiRole.USER, PROMPT)), maxTokens = 128)).collect { ev ->
            if (ev is AiEvent.Delta) { if (first == null) first = now() - start; chars += ev.text.length }
        }
        val total = now() - start
        val f = first ?: total
        return BenchResult(firstTextMs = f, generationMs = total - f, chars = chars)
    }
}
