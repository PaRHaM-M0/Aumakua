package com.aumakua.app.ui.components

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.geometry.Offset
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
    var selectAllRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(selectAllRequest) {
        if (selectAllRequest > 0) {
            // Apply after TextField's own caret placement. Its InteractionSource
            // does not emit a Press/Release for every tap in an already focused editor.
            withFrameNanos { }
            value = value.copy(selection = TextRange(0, value.text.length))
        }
    }
    fun submit() {
        val input = value.text.trim()
        if (input.isNotEmpty()) { focus.clearFocus(); onSearch(input) }
    }
    BasicTextField(value = value, onValueChange = { value = it },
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
        keyboardActions = KeyboardActions(onSearch = { submit() }, onGo = { submit() },
            onDone = { submit() }, onSend = { submit() }), modifier = modifier.fillMaxWidth().testTag("page-search").pointerInput(query) {
            awaitPointerEventScope {
                var pointer: PointerId? = null
                var start = Offset.Zero
                var downAt = 0L
                var dragged = false
                while (true) {
                    // Observe only: leave native scrolling, handles, focus and long-press intact.
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.let {
                        pointer = it.id; start = it.position; downAt = it.uptimeMillis; dragged = false
                    }
                    event.changes.firstOrNull { it.id == pointer }?.let {
                        if ((it.position - start).getDistance() > viewConfiguration.touchSlop) dragged = true
                        if (it.changedToUpIgnoreConsumed()) {
                            if (!dragged && it.uptimeMillis - downAt < viewConfiguration.longPressTimeoutMillis) selectAllRequest++
                            pointer = null
                        }
                    }
                }
            }
        }.onFocusChanged {
            if (it.isFocused && !focused) value = TextFieldValue(query, TextRange(0, query.length))
            focused = it.isFocused
        })
}
