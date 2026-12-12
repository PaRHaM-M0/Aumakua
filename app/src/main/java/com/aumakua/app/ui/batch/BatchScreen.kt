package com.aumakua.app.ui.batch

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.BatchLinks
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.work.DownloadLauncher
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchScreen(container: AppContainer, onBack: () -> Unit, onQueued: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppError?>(null) }
    val parsed = remember(text) { BatchLinks.parse(text) }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.batch_title)) },
        navigationIcon = { TextButton(onClick = onBack, modifier = Modifier.testTag("batch-back")) { Text(stringResource(R.string.back)) } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.batch_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(value = text, onValueChange = { if (!busy) text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).testTag("batch-editor"),
                label = { Text(stringResource(R.string.batch_links)) }, enabled = !busy,
                minLines = 8, maxLines = 12, textStyle = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.batch_count, parsed.urls.size, parsed.duplicates))
            if (parsed.invalid.isNotEmpty()) Text(stringResource(R.string.batch_invalid, parsed.invalid.size) +
                "\n" + parsed.invalid.take(5).joinToString("\n"), color = MaterialTheme.colorScheme.error)
            error?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
            Button(modifier = Modifier.fillMaxWidth().testTag("batch-start"),
                enabled = !busy && parsed.urls.isNotEmpty() && parsed.invalid.isEmpty(), onClick = {
                    busy = true; error = null
                    scope.launch {
                        try { DownloadLauncher.launchBatch(container, parsed.urls); text = ""; onQueued() }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { error = AppError.fromThrowable(e) }
                        finally { busy = false }
                    }
                }) { Text(stringResource(if (busy) R.string.batch_queuing else R.string.batch_start)) }
        }
    }
}
