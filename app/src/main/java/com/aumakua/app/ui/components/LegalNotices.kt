package com.aumakua.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LegalNotices(trigger: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current
    trigger { open = true }
    LaunchedEffect(open) {
        if (open && text.isEmpty()) text = withContext(Dispatchers.IO) {
            context.assets.list("licenses").orEmpty().sorted().joinToString("\n\n────────\n\n") { file ->
                "$file\n\n" + context.assets.open("licenses/$file").bufferedReader().use { it.readText() }
            }
        }
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        modifier = Modifier.testTag("legal-notices-dialog"),
        title = { Text(stringResource(R.string.legal_notices)) },
        text = {
            SelectionContainer {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.media_download_legal_title), fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.media_download_legal_body), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            }
        }, confirmButton = {
            TextButton(onClick = { open = false }, modifier = Modifier.testTag("legal-notices-close")) {
                Text(stringResource(R.string.back))
            }
        })
}
