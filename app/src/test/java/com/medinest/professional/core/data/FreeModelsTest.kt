package com.medinest.professional.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Free cloud models are recognised so they can be kept out of patient chats. */
class FreeModelsTest {
    @Test fun freeSuffixIsRecognised() {
        assertTrue(FreeModels.isFree("meta-llama/llama-3.3-70b-instruct:free"))
        assertTrue(FreeModels.isFree("google/gemma-3-27b-it:FREE"))
        assertFalse(FreeModels.isFree("google/gemini-2.5-flash"))
        assertFalse(FreeModels.isFree("gpt-4o-mini"))
        assertFalse(FreeModels.isFree("freedom-model"))
    }
}
