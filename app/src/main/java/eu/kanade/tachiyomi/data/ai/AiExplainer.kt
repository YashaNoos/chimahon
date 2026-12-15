package eu.kanade.tachiyomi.data.ai

import chimahon.ai.AiExplainRequest
import chimahon.ai.AiExplanation
import chimahon.ai.ExplanationCache
import chimahon.ai.GeminiClient
import eu.kanade.tachiyomi.ui.dictionary.DictionaryPreferences

/** Glues settings, cache and the Gemini client together for the reader. */
class AiExplainer(
    private val preferences: DictionaryPreferences,
    private val client: GeminiClient,
    private val cache: ExplanationCache,
) {
    /** True when the feature is on and a key is set, so the Explain button can show. */
    fun isAvailable(): Boolean =
        preferences.aiExplainEnabled().get() && preferences.geminiApiKey().get().isNotBlank()

    /**
     * Returns the cached explanation when there is one, unless [forceRefresh] is set;
     * otherwise asks Gemini and stores the answer.
     */
    suspend fun explain(request: AiExplainRequest, forceRefresh: Boolean = false): AiExplanation {
        if (!forceRefresh) {
            cache.get(request)?.let { return it }
        }
        val explanation = client.explain(
            request = request,
            apiKey = preferences.geminiApiKey().get(),
            model = preferences.geminiModel().get(),
        )
        cache.put(request, explanation)
        return explanation
    }

    suspend fun testKey() {
        client.testKey(preferences.geminiApiKey().get(), preferences.geminiModel().get())
    }

    suspend fun cacheSizeBytes(): Long = cache.sizeBytes()

    suspend fun clearCache() = cache.clear()
}
