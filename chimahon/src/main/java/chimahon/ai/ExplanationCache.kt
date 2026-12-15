package chimahon.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Stores explanations per bubble as small JSON files, so reopening a bubble is
 * instant, free and works offline. Kept apart from the OCR cache so clearing
 * OCR doesn't wipe explanations.
 */
class ExplanationCache(private val dir: File) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun get(request: AiExplainRequest): AiExplanation? = withContext(Dispatchers.IO) {
        val file = fileFor(request)
        if (!file.isFile) return@withContext null
        try {
            json.decodeFromString(AiExplanation.serializer(), file.readText())
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    suspend fun put(request: AiExplainRequest, explanation: AiExplanation) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val file = fileFor(request)
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(AiExplanation.serializer(), explanation))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dir.deleteRecursively()
        Unit
    }

    private fun fileFor(request: AiExplainRequest): File = File(dir, "${key(request)}.json")

    companion object {
        /** Bump when the prompt or format changes enough to make old answers stale. */
        private const val FORMAT_VERSION = 1

        internal fun key(request: AiExplainRequest): String {
            val raw = listOf(
                FORMAT_VERSION,
                request.mangaId ?: "",
                request.chapterId ?: "",
                request.pageIndex ?: "",
                request.bubbleText.trim(),
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(40)
        }
    }
}
