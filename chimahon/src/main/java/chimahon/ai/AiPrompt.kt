package chimahon.ai

/** Builds the prompt sent to the model. Kept free of Android code so it can be unit-tested. */
object AiPrompt {

    /** Upper bound on the page text we send, to keep requests small on text-heavy pages. */
    private const val MAX_PAGE_CHARS = 4_000

    val SYSTEM = """
        You are a Japanese tutor explaining manga dialogue to an English-speaking learner.
        The text comes from OCR and may contain errors: fix obvious ones silently and mention uncertain ones in "notes".
        Explain only the bubble marked with >>>. Use the other bubbles only as context (who is speaking, what happened).
        Always answer in English.
        Reply with JSON only, matching this shape:
        {"translation": natural English translation,
         "literal": closer word-for-word rendering, or "" if the same,
         "breakdown": [{"japanese": word or phrase as written, "reading": reading in hiragana, "meaning": English meaning, "grammar": grammar point, conjugation or particle use, or ""}],
         "notes": casual speech, omitted subjects, nuance or OCR doubts, or ""}
        Cover every meaningful word or phrase of the bubble in "breakdown", in order.
    """.trimIndent()

    fun userMessage(request: AiExplainRequest): String {
        val bubbles = request.pageTexts.ifEmpty { listOf(request.bubbleText) }
        val target = if (request.pageTexts.isEmpty()) 0 else request.bubbleIndex
        val lines = bubbles.mapIndexed { i, text ->
            val clean = text.replace('\n', ' ').trim()
            if (i == target) ">>> ${i + 1}. $clean" else "    ${i + 1}. $clean"
        }
        val pageText = trimAroundTarget(lines, target)
        val markedTargetMissing = target !in bubbles.indices
        return buildString {
            appendLine("Bubbles on this manga page, in reading order:")
            appendLine(pageText)
            appendLine()
            if (markedTargetMissing) {
                appendLine("Explain this bubble: ${request.bubbleText}")
            } else {
                appendLine("Explain the bubble marked >>>.")
            }
        }
    }

    /** Keeps the target line and as many neighbours as fit in [MAX_PAGE_CHARS]. */
    private fun trimAroundTarget(lines: List<String>, target: Int): String {
        if (lines.sumOf { it.length + 1 } <= MAX_PAGE_CHARS || target !in lines.indices) {
            return lines.joinToString("\n").take(MAX_PAGE_CHARS)
        }
        var lo = target
        var hi = target
        var used = lines[target].length + 1
        while (true) {
            val canLo = lo > 0 && used + lines[lo - 1].length + 1 <= MAX_PAGE_CHARS
            val canHi = hi < lines.lastIndex && used + lines[hi + 1].length + 1 <= MAX_PAGE_CHARS
            if (!canLo && !canHi) break
            if (canLo) {
                lo--
                used += lines[lo].length + 1
            }
            if (canHi) {
                hi++
                used += lines[hi].length + 1
            }
        }
        return lines.subList(lo, hi + 1).joinToString("\n")
    }
}
