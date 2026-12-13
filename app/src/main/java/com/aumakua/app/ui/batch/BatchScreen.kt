package com.aumakua.app.ui.batch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.BatchLinks
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.ui.preview.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchScreen(container: AppContainer, onBack: () -> Unit, onQueued: () -> Unit) {
    val vm: BatchViewModel = viewModel(factory = BatchViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var queuing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var choices by remember { mutableStateOf(emptyMap<String, Int>()) }
    var qualityOpen by remember { mutableStateOf(false) }
    var zip by rememberSaveable { mutableStateOf(true) }
    val parsed = remember(text) { BatchLinks.parse(text) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val allKeys = state.entries.flatMapIndexed { ei, e ->
        e.posts.flatMapIndexed { pi, p -> p.items.map { BatchViewModel.key(ei, pi, it.index) } } +
            e.external.indices.map { BatchViewModel.key(ei, -1, it) }
    }.toSet()
    val qualityEntries = state.entries.flatMapIndexed { ei, entry ->
        entry.posts.flatMapIndexed { pi, post -> post.items.filter { it.isVideo }.map { item ->
            QualityEntry(BatchViewModel.key(ei, pi, item.index), "${post.ownerUsername} · #${item.index}",
                item.videoVariants.map { v -> if (v.width > 0 && v.height > 0) minOf(v.width, v.height) else maxOf(v.width, v.height) }.filter { it > 0 })
        } } + entry.external.mapIndexedNotNull { index, item ->
            if (!item.isVideo) null else QualityEntry(BatchViewModel.key(ei, -1, index), item.title, item.resolutions(1))
        }
    }
    if (qualityOpen) VideoQualityDialog(qualityEntries, choices,
        { id, edge -> choices = choices + (id to edge) }, { qualityOpen = false })
    fun toggle(key: String) { selected = if (key in selected) selected - key else selected + key }

    com.aumakua.app.ui.theme.GlassPage(stringResource(R.string.batch_title), onBack, "batch-back", actions = {
        IconButton(onClick = { qualityOpen = true }, enabled = qualityEntries.isNotEmpty()) {
            Icon(Icons.Default.Settings, stringResource(R.string.video_quality))
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    OutlinedTextField(value = text, onValueChange = { text = BatchLinks.separateLinks(it) },
                        modifier = Modifier.fillMaxWidth().testTag("batch-editor"),
                        label = { Text(stringResource(R.string.batch_links)) }, enabled = !state.busy && !queuing,
                        minLines = 4, maxLines = 10)
                    Text(stringResource(R.string.batch_count, parsed.urls.size, parsed.duplicates))
                    if (parsed.invalid.isNotEmpty()) Text(stringResource(R.string.batch_invalid, parsed.invalid.size),
                        color = MaterialTheme.colorScheme.error)
                    Button(modifier = Modifier.fillMaxWidth().testTag("batch-start"),
                        enabled = !state.busy && !queuing && parsed.urls.isNotEmpty() && parsed.invalid.isEmpty(),
                        onClick = { selected = emptySet(); choices = emptyMap(); error = null; vm.scan(parsed.urls) }) {
                        Text(stringResource(R.string.batch_scan_preview))
                    }
                    if (state.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("${state.scanned} / ${state.total}")
                        TextButton(onClick = vm::stop) { Text(stringResource(R.string.batch_stop_scan)) }
                    }
                    if (!state.busy && state.scanned < state.total) Text(stringResource(R.string.batch_scan_partial, state.scanned, state.total))
                    if (allKeys.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { selected = allKeys }) { Text(stringResource(R.string.select_all)) }
                            TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.clear_selection)) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(zip, { zip = it }); Text(stringResource(R.string.browser_zip))
                        }
                    }
                }
                state.entries.forEachIndexed { ei, entry ->
                    item(key = "source:$ei") {
                        Text("${ei + 1} · ${entry.url}", style = MaterialTheme.typography.labelMedium)
                        entry.error?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
                    }
                    itemsIndexed(entry.posts, key = { pi, _ -> "post:$ei:$pi" }) { pi, post ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                    com.aumakua.app.engine.ThumbnailMedia.from(post))
                                Text("@${post.ownerUsername}", style = MaterialTheme.typography.titleMedium)
                                post.items.forEach { item ->
                                    val key = BatchViewModel.key(ei, pi, item.index)
                                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clickable { toggle(key) }) {
                                        AsyncImage(item.imageUrl ?: post.thumbUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                        Checkbox(key in selected, { toggle(key) }, Modifier.align(Alignment.TopEnd))
                                        if (item.isVideo) Text("▶", Modifier.align(Alignment.Center), style = MaterialTheme.typography.headlineLarge)
                                    }
                                }
                                var details by remember { mutableStateOf(false) }
                                TextButton(onClick = { details = !details }) { Text(stringResource(R.string.preview_details) + if (details) " ▲" else " ▼") }
                                if (details) DetailsContent(post, container.settings, context.resources.configuration.locales[0],
                                    { caption -> (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("caption", caption)) },
                                    { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } })
                            }
                        }
                    }
                    itemsIndexed(entry.external, key = { index, _ -> "external:$ei:$index" }) { index, item ->
                        val key = BatchViewModel.key(ei, -1, index)
                        Card(Modifier.fillMaxWidth().clickable { toggle(key) }) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(key in selected, { toggle(key) })
                                    Text(item.title, Modifier.weight(1f))
                                }
                                com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                    com.aumakua.app.engine.ThumbnailMedia.from(item, item.sourceUrl ?: entry.url))
                                AsyncImage(item.thumbnail, null, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit)
                                var captionOpen by remember { mutableStateOf(false) }
                                if (!item.caption.isNullOrBlank()) {
                                    TextButton(onClick = { captionOpen = !captionOpen }) { Text(stringResource(R.string.preview_caption_toggle)) }
                                    if (captionOpen) Text(item.caption)
                                }
                            }
                        }
                    }
                }
            }
            error?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
            if (allKeys.isNotEmpty()) Button(modifier = Modifier.fillMaxWidth(), enabled = !state.busy && !queuing, onClick = {
                queuing = true; error = null
                scope.launch {
                    try { vm.download(selected, zip, choices); onQueued() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { error = AppError.fromThrowable(e) }
                    finally { queuing = false }
                }
            }) { Text(stringResource(if (selected.isEmpty()) R.string.preview_download_all else R.string.preview_download_selected)) }
        }
    }
}
