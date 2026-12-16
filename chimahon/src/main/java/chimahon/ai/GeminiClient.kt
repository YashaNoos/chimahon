package chimahon.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A failure the UI can show as-is. */
class AiExplainException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Minimal Gemini REST client for bubble explanations.
 * The API key is sent in a header and is never logged.
 */
class GeminiClient(
    httpClient: OkHttpClient = OkHttpClient(),
) {
    private val client = httpClient.newBuilder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun explain(request: AiExplainRequest, apiKey: String, model: String): AiExplanation {
        val body = buildRequestBody(request).toString()
        val text = generate(body, apiKey, model)
        return parseExplanation(text)
    }

    /** Sends a tiny request so the settings screen can check a key. */
    suspend fun testKey(apiKey: String, model: String) {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(userContent("Reply with the word OK."))
            }
        }.toString()
        generate(body, apiKey, model)
    }

    private suspend fun generate(body: String, apiKey: String, model: String): String = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw AiExplainException("Add your Gemini API key in Settings > OCR > AI explanations.")
        val modelId = model.trim().removePrefix("models/").ifBlank { DEFAULT_MODEL }
        val httpRequest = Request.Builder()
            .url("$BASE_URL/models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey.trim())
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val (code, responseText) = try {
            client.newCall(httpRequest).execute().use { it.code to it.body.string() }
        } catch (e: IOException) {
            val detail = listOfNotNull(e::class.simpleName, e.message).joinToString(": ")
            throw AiExplainException("Couldn't reach Gemini. Check your connection.\n($detail)", e)
        }
        if (code !in 200..299) throw AiExplainException(errorMessage(code, responseText))
        extractText(responseText)
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-flash-latest"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        internal fun buildRequestBody(request: AiExplainRequest): JsonObject = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { add(buildJsonObject { put("text", AiPrompt.SYSTEM) }) }
            }
            putJsonArray("contents") {
                add(userContent(AiPrompt.userMessage(request)))
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseJsonSchema", RESPONSE_SCHEMA)
                put("temperature", 0.3)
            }
        }

        private fun userContent(text: String) = buildJsonObject {
            put("role", "user")
            putJsonArray("parts") { add(buildJsonObject { put("text", text) }) }
        }

        private val RESPONSE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("translation") { put("type", "string") }
                putJsonObject("literal") { put("type", "string") }
                putJsonObject("breakdown") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("japanese") { put("type", "string") }
                            putJsonObject("reading") { put("type", "string") }
                            putJsonObject("meaning") { put("type", "string") }
                            putJsonObject("grammar") { put("type", "string") }
                        }
                        put("required", stringArray("japanese", "meaning"))
                    }
                }
                putJsonObject("notes") { put("type", "string") }
            }
            put("required", stringArray("translation", "breakdown"))
        }

        private fun stringArray(vararg values: String): JsonArray = buildJsonArray {
            values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
        }

        /** Joins the text parts of the first candidate. */
        internal fun extractText(responseText: String): String {
            val root = try {
                json.parseToJsonElement(responseText).jsonObject
            } catch (e: Exception) {
                throw AiExplainException("Gemini sent an unreadable reply.", e)
            }
            val candidate = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
            if (candidate == null) {
                val blockReason = (root["promptFeedback"] as? JsonObject)
                    ?.get("blockReason")?.jsonPrimitive?.contentOrNull
                throw AiExplainException(
                    if (blockReason != null) "Gemini blocked this request ($blockReason)." else "Gemini returned no answer.",
                )
            }
            val parts = (candidate["content"] as? JsonObject)?.get("parts")?.jsonArray.orEmpty()
            val text = parts.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }.joinToString("")
            if (text.isBlank()) {
                val finish = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
                throw AiExplainException("Gemini returned an empty answer${finish?.let { " ($it)" } ?: ""}.")
            }
            return text
        }

        /** Parses the model's JSON, tolerating code fences or text around it. */
        internal fun parseExplanation(text: String): AiExplanation {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) throw AiExplainException("Gemini's answer wasn't in the expected format.")
            val explanation = try {
                json.decodeFromString(AiExplanation.serializer(), text.substring(start, end + 1))
            } catch (e: Exception) {
                throw AiExplainException("Gemini's answer wasn't in the expected format.", e)
            }
            if (explanation.translation.isBlank() && explanation.breakdown.isEmpty()) {
                throw AiExplainException("Gemini returned an empty explanation.")
            }
            return explanation
        }

        internal fun errorMessage(code: Int, responseText: String): String {
            val apiMessage = try {
                (json.parseToJsonElement(responseText).jsonObject["error"] as? JsonObject)
                    ?.get("message")?.jsonPrimitive?.contentOrNull
            } catch (_: Exception) {
                null
            }
            val summary = when (code) {
                400 -> if (apiMessage?.contains("API key", ignoreCase = true) == true) "Your Gemini API key isn't valid." else "Gemini rejected the request."
                401, 403 -> "Your Gemini API key isn't valid or lacks access."
                404 -> "That Gemini model wasn't found. Check the model name in settings."
                429 -> "Gemini quota or rate limit reached. Try again later."
                in 500..599 -> "Gemini is having problems. Try again later."
                else -> "Gemini request failed (HTTP $code)."
            }
            return if (apiMessage.isNullOrBlank() || code in 401..403) summary else "$summary\n$apiMessage"
        }
    }
}
