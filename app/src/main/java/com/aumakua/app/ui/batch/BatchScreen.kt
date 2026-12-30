package com.aumakua.app.ui.batch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.text.style.TextOverflow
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
fun BatchScreen(container: AppContainer, onBack: () -> Unit, onQueued: () -> Unit, onOpenProfile: (String) -> Unit = {}) {
    val vm: BatchViewModel = viewModel(factory = BatchViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var queuing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var choices by remember { mutableStateOf(emptyMap<String, Int>()) }
    var qualityOpen by remember { mutableStateOf(false) }
    var zip by rememberSaveable { mutableStateOf(true) }
    var detail by remember { mutableStateOf<com.aumakua.app.engine.PostInfo?>(null) }
    var externalDetail by remember { mutableStateOf<com.aumakua.app.engine.ExternalMedia?>(null) }
    val parsed = remember(text) { BatchLinks.parse(text) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val allKeys = state.entries.flatMapIndexed { ei, e ->
        e.posts.flatMapIndexed { pi, p -> p.items.map { BatchViewModel.key(ei, pi, it.index) } } +
            e.external.indices.map { BatchViewModel.key(ei, -1, it) }
    }.toSet()
    val selectedMediaCount = remember(state.entries, selected) {
        BatchViewModel.selectedItemCount(state.entries, selected)
    }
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

    detail?.let { post ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text("@${post.ownerUsername}") },
            text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                post.items.forEach { item -> AsyncImage(item.imageUrl ?: post.thumbUrl, null,
                    Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit) }
                DetailsContent(post, container.settings, context.resources.configuration.locales[0],
                    { caption -> (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("caption", caption)) },
                    { target -> runCatching { com.aumakua.app.ui.components.ExternalLinks.open(context, target) } },
                    onOpenProfile = onOpenProfile, extraActions = { modifier ->
                        com.aumakua.app.ui.components.ThumbnailDownloadButton(container, com.aumakua.app.engine.ThumbnailMedia.from(post), modifier)
                    })
            } }, confirmButton = { TextButton({ detail = null }) { Text(stringResource(R.string.close)) } })
    }
    externalDetail?.let { item ->
        AlertDialog(onDismissRequest = { externalDetail = null }, title = { Text(item.title) },
            text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                AsyncImage(item.thumbnail, null, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit)
                item.caption?.let { Text(it) }
                if (item.isVideo) TextButton({ externalDetail = null; qualityOpen = true }) { Text(stringResource(R.string.video_quality)) }
            } }, confirmButton = { TextButton({ externalDetail = null }) { Text(stringResource(R.string.close)) } })
    }
    com.aumakua.app.ui.theme.GlassPage(stringResource(R.string.batch_title), onBack, "batch-back", actions = {
        IconButton(onClick = { qualityOpen = true }, enabled = qualityEntries.isNotEmpty()) {
            Icon(Icons.Default.Settings, stringResource(R.string.video_quality))
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f).testTag("batch-post-grid"),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = text, onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().testTag("batch-editor"),
                        label = { Text(stringResource(R.string.batch_links)) }, enabled = !state.busy && !queuing,
                        minLines = 4, maxLines = 10)
                    Text(stringResource(R.string.batch_count, parsed.urls.size, parsed.duplicates))
                    if (parsed.invalid.isNotEmpty()) Text(stringResource(R.string.batch_invalid, parsed.invalid.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (parsed.urls.isEmpty()) Text(stringResource(R.string.batch_no_processable_links),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("batch-no-links"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(modifier = Modifier.weight(1f).testTag("batch-clean"),
                            enabled = !state.busy && !queuing,
                            onClick = { text = BatchLinks.numbered(parsed.urls) }) {
                            Text(stringResource(R.string.batch_clean_links))
                        }
                        Button(modifier = Modifier.weight(1f).testTag("batch-start"),
                            // Malformed/unsupported candidates and prose are omitted;
                            // any supported links in the same input remain scannable.
                            enabled = !state.busy && !queuing && parsed.urls.isNotEmpty(),
                            onClick = {
                                val cleanLinks = parsed.urls
                                text = BatchLinks.numbered(cleanLinks)
                                selected = emptySet(); choices = emptyMap(); error = null
                                vm.scan(cleanLinks, rejectedInputs = parsed.invalid.size)
                            }) {
                            Text(stringResource(R.string.batch_scan_preview))
                        }
                    }
                    if (state.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("${state.scanned} / ${state.total}")
                        TextButton(onClick = vm::stop) { Text(stringResource(R.string.batch_stop_scan)) }
                    } else if (state.entries.isNotEmpty()) {
                        val failures = state.entries.count { it.error != null }
                        Text(stringResource(R.string.batch_scan_result, state.entries.size - failures, failures),
                            modifier = Modifier.testTag("batch-scan-summary"),
                            color = if (failures == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    }
                    if (!state.busy && state.rejectedInputs > 0) Text(
                        stringResource(R.string.batch_scan_rejected, state.rejectedInputs),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!state.busy && state.scanned < state.total) Text(stringResource(R.string.batch_scan_partial, state.scanned, state.total))
                    if (allKeys.isNotEmpty()) {
                        com.aumakua.app.ui.components.SelectionActions({ selected = allKeys },
                            { selected = emptySet() }, selected.isNotEmpty())
                        com.aumakua.app.ui.components.DownloadModeControl(zip, { zip = it }, !queuing && !state.busy)
                        }
                }
                }
                state.entries.forEachIndexed { ei, entry ->
                    if (entry.error != null) item(key = "source:$ei", span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${ei + 1} · ${entry.url}", style = MaterialTheme.typography.labelSmall)
                            Text(errorMessage(entry.error), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    itemsIndexed(entry.posts, key = { pi, _ -> "post:$ei:$pi" }) { pi, post ->
                        val keys = post.items.map { BatchViewModel.key(ei, pi, it.index) }.toSet()
                        BatchPostTile(post.thumbUrl ?: post.items.firstOrNull()?.imageUrl, post.ownerUsername, ei + 1,
                            maxOf(post.sourceItemCount, post.items.size) > 1, post.items.any { it.isVideo },
                            keys.isNotEmpty() && selected.containsAll(keys),
                            { selected = if (selected.containsAll(keys)) selected - keys else selected + keys },
                            { detail = post }) {
                            com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                com.aumakua.app.engine.ThumbnailMedia.from(post), Modifier.fillMaxWidth(), stringResource(R.string.thumbnail_short))
                        }
                    }
                    itemsIndexed(entry.external, key = { index, _ -> "external:$ei:$index" }) { index, item ->
                        val key = BatchViewModel.key(ei, -1, index)
                        BatchPostTile(item.thumbnail, item.owner, ei + 1, false, item.isVideo, key in selected,
                            { toggle(key) }, { externalDetail = item }) {
                            com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                com.aumakua.app.engine.ThumbnailMedia.from(item, item.sourceUrl ?: entry.url),
                                Modifier.fillMaxWidth(), stringResource(R.string.thumbnail_short))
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
            }) { Text(stringResource(if (selected.isEmpty()) R.string.preview_download_all else R.string.preview_download_selected) + if (selected.isNotEmpty()) " ($selectedMediaCount)" else "") }
        }
    }
}

/** One tile is one post, never one full-width row per carousel slide. */
@Composable
internal fun BatchPostTile(image: String?, owner: String, ordinal: Int, carousel: Boolean, video: Boolean,
    selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, thumbnailAction: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("batch-post-tile").clickable(onClick = onOpen),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            AsyncImage(image, owner, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Checkbox(selected, { onToggle() }, Modifier.align(Alignment.TopStart).size(36.dp).testTag("batch-post-select"))
            if (carousel || video) Surface(Modifier.align(Alignment.BottomEnd).padding(4.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp),
                color = androidx.compose.ui.graphics.Color.Black.copy(alpha = .5f), contentColor = androidx.compose.ui.graphics.Color.White) {
                Icon(if (carousel) Icons.Outlined.FilterNone else Icons.Default.PlayArrow,
                    if (carousel) "Carousel" else "Video", Modifier.padding(3.dp).size(18.dp))
            }
        }
        Text("@$owner", Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 3.dp).testTag("batch-post-owner"),
            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("$ordinal", Modifier.padding(3.dp).testTag("batch-post-ordinal"), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
            Box(Modifier.weight(1f)) { thumbnailAction() }
        }
    }
}
