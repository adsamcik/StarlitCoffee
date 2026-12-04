package com.adsamcik.starlitcoffee.ui.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import com.adsamcik.starlitcoffee.util.CoffeeInputSuggestion
import com.adsamcik.starlitcoffee.util.CoffeeInputSuggestionEngine

/**
 * Free-form text field with ranked history and library suggestions.
 * Suggestions never constrain the entered value; selecting one replaces the active
 * comma-separated token when [multiValue] is enabled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestingTextField(
    readFormValue: () -> String,
    onValueChange: (String) -> Unit,
    label: String,
    suggestions: List<CoffeeInputSuggestion>,
    modifier: Modifier = Modifier,
    maxSuggestions: Int = 6,
    singleLine: Boolean = true,
    multiValue: Boolean = false,
    enabled: Boolean = true,
    onFocusChanged: (Boolean) -> Unit = {},
    isError: Boolean = false,
    textStyle: TextStyle? = null,
    suggestOnEmpty: Boolean = true,
    onNext: (() -> Unit)? = null,
) {
    var hasFocus by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    val value = readFormValue()
    val fieldState = remember { TextFieldState(value, initialSelection = TextRange(value.length)) }
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    var lastPublishedText by remember { mutableStateOf(value) }

    fun publishEdit(reopenSuggestions: Boolean = true) {
        val text = fieldState.text.toString()
        if (text == lastPublishedText) return
        lastPublishedText = text
        if (reopenSuggestions && hasFocus) menuExpanded = true
        latestOnValueChange(text)
    }

    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect { publishEdit() }
    }
    SideEffect {
        val latestFormValue = readFormValue()
        // A form update can replace the editor only after local input has been published.
        if (latestFormValue != lastPublishedText && fieldState.text.toString() == lastPublishedText) {
            lastPublishedText = latestFormValue
            fieldState.setTextAndPlaceCursorAtEnd(latestFormValue)
        }
    }
    val text = fieldState.text.toString()
    val cursorIndex = fieldState.selection.end
    val rankedSuggestions by remember(
        text,
        cursorIndex,
        suggestions,
        maxSuggestions,
        multiValue,
        suggestOnEmpty,
    ) {
        derivedStateOf {
            if (!suggestOnEmpty && text.isBlank()) return@derivedStateOf emptyList()
            CoffeeInputSuggestionEngine.rank(
                input = text,
                suggestions = suggestions,
                maxResults = maxSuggestions,
                multiValue = multiValue,
                cursorIndex = cursorIndex,
            ).filter {
                CoffeeInputSuggestionEngine.accept(
                    currentValue = text,
                    suggestion = it,
                    multiValue = multiValue,
                    cursorIndex = cursorIndex,
                ) != text
            }
        }
    }
    val showSuggestions = enabled && hasFocus && menuExpanded && rankedSuggestions.isNotEmpty()

    ExposedDropdownMenuBox(
        expanded = showSuggestions,
        onExpandedChange = { expanded ->
            if (enabled && hasFocus) menuExpanded = expanded
        },
        modifier = modifier.fillMaxWidth(),
    ) {
        val fieldModifier = Modifier
            .fillMaxWidth()
            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled && rankedSuggestions.isNotEmpty())
            .onFocusChanged {
                hasFocus = it.isFocused
                if (it.isFocused) menuExpanded = true else publishEdit(reopenSuggestions = false)
                onFocusChanged(it.isFocused)
            }
        val fieldTrailingIcon: (@Composable () -> Unit)? = when {
            isError -> ({ Icon(Icons.Outlined.WarningAmber, contentDescription = null) })
            rankedSuggestions.isNotEmpty() -> ({ ExposedDropdownMenuDefaults.TrailingIcon(expanded = showSuggestions) })
            else -> null
        }
        TextField(
            state = fieldState,
            label = { Text(label) },
            textStyle = textStyle ?: MaterialTheme.typography.bodyLarge,
            shape = MaterialTheme.shapes.small,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
            keyboardOptions = KeyboardOptions(imeAction = if (onNext == null) ImeAction.Default else ImeAction.Next),
            onKeyboardAction = onNext?.let { next ->
                KeyboardActionHandler {
                    publishEdit(reopenSuggestions = false)
                    next()
                }
            },
            enabled = enabled,
            isError = isError,
            trailingIcon = fieldTrailingIcon,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = MaterialTheme.colorScheme.error,
            ),
            modifier = fieldModifier,
        )

        ExposedDropdownMenu(
            expanded = showSuggestions,
            onDismissRequest = { menuExpanded = false },
        ) {
            for (suggestion in rankedSuggestions) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    enabled = enabled,
                    onClick = {
                        val accepted = CoffeeInputSuggestionEngine.acceptWithSelection(
                            currentValue = fieldState.text.toString(),
                            suggestion = suggestion,
                            multiValue = multiValue,
                            cursorIndex = fieldState.selection.end,
                        )
                        fieldState.edit {
                            replace(0, length, accepted.value)
                            selection = TextRange(accepted.cursorIndex)
                        }
                        menuExpanded = false
                        publishEdit(reopenSuggestions = false)
                    },
                )
            }
        }
    }
}
