package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared keyboard options, sentence auto-capitalization, and IME cursor-tracking helpers.
 * Ensures the active cursor line and text fields stay visibly above the soft keyboard
 * as the keyboard animates up or as the user types multiline content.
 */
object SentenceTextFormatter {
    fun autoCapitalize(input: String): String {
        if (input.isEmpty()) return input
        val out = StringBuilder(input.length)
        var capitalizeNext = true
        for (ch in input) {
            when {
                capitalizeNext && ch.isLetter() -> {
                    out.append(ch.uppercaseChar())
                    capitalizeNext = false
                }
                ch == '.' || ch == '!' || ch == '?' || ch == '\n' -> {
                    out.append(ch)
                    capitalizeNext = true
                }
                !ch.isWhitespace() -> {
                    out.append(ch)
                    if (ch != '"' && ch != '\'' && ch != '(' && ch != '[' && ch != '“' && ch != '‘') {
                        capitalizeNext = false
                    }
                }
                else -> out.append(ch)
            }
        }
        return out.toString()
    }
}

fun sentenceKeyboardOptions(
    imeAction: ImeAction = ImeAction.Default,
    autoCorrectEnabled: Boolean = true
): KeyboardOptions = KeyboardOptions(
    capitalization = KeyboardCapitalization.Sentences,
    autoCorrectEnabled = autoCorrectEnabled,
    keyboardType = KeyboardType.Text,
    imeAction = imeAction
)

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bringIntoViewOnFocus(): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    var isFocused by remember { mutableStateOf(false) }

    // Re-scroll whenever the keyboard height changes while this input has focus
    LaunchedEffect(isFocused, imeBottom) {
        if (isFocused) {
            delay(if (imeBottom > 0) 60L else 180L)
            runCatching { requester.bringIntoView() }
        }
    }

    this
        .bringIntoViewRequester(requester)
        .onFocusEvent { state ->
            isFocused = state.isFocused
            if (state.isFocused) {
                scope.launch {
                    delay(180L)
                    runCatching { requester.bringIntoView() }
                }
            }
        }
}

/**
 * Helper for multiline TextField/OutlinedTextField cursor tracing:
 * scrolls the container so the exact caret rect plus breathing room stays above the keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
fun trackCursorIntoView(
    requester: BringIntoViewRequester,
    scope: CoroutineScope,
    layoutResult: TextLayoutResult?,
    cursorOffset: Int,
    extraBottomPx: Float = 96f
) {
    val layout = layoutResult ?: return
    val textLen = layout.layoutInput.text.length
    val safeOffset = cursorOffset.coerceIn(0, textLen)
    val rawRect = runCatching { layout.getCursorRect(safeOffset) }.getOrNull() ?: return
    val targetRect = Rect(
        left = rawRect.left,
        top = (rawRect.top - 24f).coerceAtLeast(0f),
        right = rawRect.right,
        bottom = rawRect.bottom + extraBottomPx
    )
    scope.launch {
        runCatching { requester.bringIntoView(targetRect) }
    }
}
