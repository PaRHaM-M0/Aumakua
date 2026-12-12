package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LegalNotices() {
    var open by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.legal_notices)) }
    LaunchedEffect(open) {
        if (open && text.isEmpty()) text = withContext(Dispatchers.IO) {
            context.assets.list("licenses").orEmpty().sorted().joinToString("\n\n────────\n\n") { file ->
                "$file\n\n" + context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
            }
        }
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(R.string.legal_notices)) },
        text = {
            SelectionContainer {
                Text(text, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.back)) } })
}
