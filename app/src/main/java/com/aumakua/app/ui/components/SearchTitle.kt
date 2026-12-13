package com.aumakua.app.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

@Composable
fun SearchTitle(title: String, query: String, onSearch: (String) -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    var value by remember(query) { mutableStateOf(TextFieldValue(query)) }
    val focus = LocalFocusManager.current
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { event ->
            if (event is PressInteraction.Release) {
                androidx.compose.runtime.withFrameNanos { }
                value = value.copy(selection = TextRange(0, value.text.length))
            }
        }
    }
    BasicTextField(value = value, onValueChange = { value = it }, interactionSource = interactions,
        // Never swap the editor's value for the display label: the tap/selection
        // event can otherwise write that stale label back over the real URL.
        singleLine = true, textStyle = MaterialTheme.typography.titleMedium.copy(
            color = if (focused) MaterialTheme.colorScheme.onSurface else Color.Transparent),
        decorationBox = { editor ->
            Box {
                editor()
                if (!focused) Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            val input = value.text.trim()
            if (input.isNotEmpty()) { focus.clearFocus(); onSearch(input) }
        }), modifier = modifier.fillMaxWidth().testTag("page-search").onFocusChanged {
            if (it.isFocused && !focused) value = TextFieldValue(query, TextRange(0, query.length))
            focused = it.isFocused
        })
}
