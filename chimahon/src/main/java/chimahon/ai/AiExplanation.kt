package chimahon.ai

import kotlinx.serialization.Serializable

/** One explained piece of the bubble: a word or short phrase with its grammar. */
@Serializable
data class AiBreakdownItem(
    val japanese: String = "",
    val reading: String = "",
    val meaning: String = "",
    val grammar: String = "",
)

/** Structured explanation of one speech bubble, as returned by the model. */
@Serializable
data class AiExplanation(
    val translation: String = "",
    val literal: String = "",
    val breakdown: List<AiBreakdownItem> = emptyList(),
    val notes: String = "",
)

/**
 * What the reader knows about the tapped bubble.
 *
 * @param pageTexts every OCR bubble on the page, in reading order
 * @param bubbleIndex index of the tapped bubble in [pageTexts]
 */
data class AiExplainRequest(
    val bubbleText: String,
    val pageTexts: List<String>,
    val bubbleIndex: Int,
    val mangaId: Long?,
    val chapterId: Long?,
    val pageIndex: Int?,
)
