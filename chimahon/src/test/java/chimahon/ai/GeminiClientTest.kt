package chimahon.ai

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GeminiClientTest {

    private val request = AiExplainRequest(
        bubbleText = "食べちゃった",
        pageTexts = listOf("おい！", "食べちゃった", "マジかよ"),
        bubbleIndex = 1,
        mangaId = 1L,
        chapterId = 2L,
        pageIndex = 3,
    )

    @Test
    fun `prompt marks only the tapped bubble`() {
        val message = AiPrompt.userMessage(request)
        assertTrue(message.contains(">>> 2. 食べちゃった"))
        assertTrue(message.contains("    1. おい！"))
        assertEquals(1, message.lines().count { it.startsWith(">>>") })
    }

    @Test
    fun `prompt falls back to bubble text without page context`() {
        val message = AiPrompt.userMessage(request.copy(pageTexts = emptyList(), bubbleIndex = -1))
        assertTrue(message.contains(">>> 1. 食べちゃった"))
    }

    @Test
    fun `prompt names the bubble when it is not on the page list`() {
        val message = AiPrompt.userMessage(request.copy(bubbleIndex = -1))
        assertTrue(message.contains("Explain this bubble: 食べちゃった"))
    }

    @Test
    fun `request body asks for JSON`() {
        val body = GeminiClient.buildRequestBody(request)
        val config = body["generationConfig"]!!.jsonObject
        assertEquals("application/json", config["responseMimeType"]!!.jsonPrimitive.content)
        assertTrue(body.toString().contains("食べちゃった"))
    }

    @Test
    fun `parses a Gemini response`() {
        val response = """
            {"candidates":[{"content":{"parts":[{"text":"```json\n{\"translation\":\"I ate it all.\",\"breakdown\":[{\"japanese\":\"食べちゃった\",\"reading\":\"たべちゃった\",\"meaning\":\"ate (all of it)\",\"grammar\":\"te-shimau\"}],\"extra\":1}\n```"}]},"finishReason":"STOP"}]}
        """.trimIndent()
        val explanation = GeminiClient.parseExplanation(GeminiClient.extractText(response))
        assertEquals("I ate it all.", explanation.translation)
        assertEquals("たべちゃった", explanation.breakdown.single().reading)
        assertEquals("", explanation.notes)
    }

    @Test
    fun `reports blocked prompts`() {
        val e = assertThrows<AiExplainException> {
            GeminiClient.extractText("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
        }
        assertTrue(e.message!!.contains("SAFETY"))
    }

    @Test
    fun `maps HTTP errors to readable messages`() {
        assertTrue(GeminiClient.errorMessage(429, "{}").contains("quota"))
        assertTrue(GeminiClient.errorMessage(403, """{"error":{"message":"secret detail"}}""").contains("key"))
    }

    @Test
    fun `cache key depends on bubble and page`() {
        val a = ExplanationCache.key(request)
        assertEquals(a, ExplanationCache.key(request.copy(pageTexts = emptyList())))
        assertNotEquals(a, ExplanationCache.key(request.copy(pageIndex = 4)))
        assertNotEquals(a, ExplanationCache.key(request.copy(bubbleText = "マジかよ")))
    }
}
