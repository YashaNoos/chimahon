package eu.kanade.tachiyomi.ui.reader.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chimahon.ai.AiBreakdownItem
import chimahon.ai.AiExplainException
import chimahon.ai.AiExplainRequest
import chimahon.ai.AiExplanation
import kotlinx.coroutines.CancellationException

private sealed interface AiSheetState {
    data object Loading : AiSheetState
    data class Loaded(val explanation: AiExplanation) : AiSheetState
    data class Failed(val message: String) : AiSheetState
}

/**
 * Bottom sheet that explains one manga speech bubble: translation on top,
 * grammar breakdown below. [explain] is called with `forceRefresh = true`
 * when the user asks to regenerate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiExplanationSheet(
    request: AiExplainRequest,
    explain: suspend (AiExplainRequest, Boolean) -> AiExplanation,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var state by remember(request) { mutableStateOf<AiSheetState>(AiSheetState.Loading) }
    // Bumped to re-run the request.
    var attempt by remember(request) { mutableIntStateOf(0) }
    var forceRefresh by remember(request) { mutableStateOf(false) }

    LaunchedEffect(request, attempt) {
        state = AiSheetState.Loading
        state = try {
            AiSheetState.Loaded(explain(request, forceRefresh))
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiExplainException) {
            AiSheetState.Failed(e.message ?: "Something went wrong.")
        } catch (e: Exception) {
            AiSheetState.Failed(e.message ?: "Something went wrong.")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SelectionContainer {
                Text(
                    text = request.bubbleText,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            HorizontalDivider()

            when (val current = state) {
                AiSheetState.Loading -> Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                is AiSheetState.Failed -> {
                    Text(
                        text = current.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = {
                        forceRefresh = false
                        attempt++
                    }) { Text("Retry") }
                }

                is AiSheetState.Loaded -> {
                    ExplanationBody(current.explanation)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = {
                            forceRefresh = true
                            attempt++
                        }) { Text("Regenerate") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplanationBody(explanation: AiExplanation) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel("Translation")
            Text(text = explanation.translation, style = MaterialTheme.typography.bodyLarge)
            if (explanation.literal.isNotBlank() && explanation.literal != explanation.translation) {
                Text(
                    text = "Literally: ${explanation.literal}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (explanation.breakdown.isNotEmpty()) {
                SectionLabel("Breakdown")
                explanation.breakdown.forEach { BreakdownRow(it) }
            }

            if (explanation.notes.isNotBlank()) {
                SectionLabel("Notes")
                Text(text = explanation.notes, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun BreakdownRow(item: AiBreakdownItem) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = item.japanese,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (item.reading.isNotBlank() && item.reading != item.japanese) {
                Text(
                    text = "  ${item.reading}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (item.meaning.isNotBlank()) {
            Text(text = item.meaning, style = MaterialTheme.typography.bodyMedium)
        }
        if (item.grammar.isNotBlank()) {
            Text(
                text = item.grammar,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
