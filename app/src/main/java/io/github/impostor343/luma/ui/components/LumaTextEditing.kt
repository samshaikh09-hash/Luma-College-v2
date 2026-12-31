package io.github.impostor343.luma.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared keyboard options and sentence auto-capitalization helpers for LUMA text inputs.
 * Ensures first letter and letters after '.', '!', '?', or newline are capitalized consistently.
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
    this
        .bringIntoViewRequester(requester)
        .onFocusEvent { state ->
            if (state.isFocused) {
                scope.launch {
                    delay(120)
                    runCatching { requester.bringIntoView() }
                }
            }
        }
}
