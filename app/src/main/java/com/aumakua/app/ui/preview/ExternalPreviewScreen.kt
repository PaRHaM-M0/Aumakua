package com.aumakua.app.ui.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.ui.theme.GlassPage
import com.aumakua.app.work.DownloadLauncher
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Extraction survives a temporary trip to downloads; explicit reload/mode changes refetch. */
internal class ExternalPreviewState : androidx.lifecycle.ViewModel() {
    var activeLink by mutableStateOf<ServiceLinks.Link?>(null)
    var rssPhotos by mutableStateOf(false)
    var media by mutableStateOf(emptyList<ExternalMedia>())
    var selected by mutableStateOf(emptySet<String>())
    var choices by mutableStateOf(emptyMap<String, Int>())
    var busy by mutableStateOf(true)
    var error by mutableStateOf<AppError?>(null)
    var retry by mutableIntStateOf(0)
    var qualityOpen by mutableStateOf(false)
    var zip by mutableStateOf(false)
    var embedInferredLyrics by mutableStateOf(false)
    private var request: Pair<Int, Boolean>? = null
    private var job: kotlinx.coroutines.Job? = null
    fun load(container: AppContainer, url: String) {
        val key = retry to rssPhotos
        if (request == key) return
        request = key
        job?.cancel()
        busy = true; error = null; media = emptyList()
        job = viewModelScope.launch {
            try {
                if (activeLink == null) activeLink = ExternalEngine.resolveLink(ServiceLinks.parse(url) ?: throw AppError.InvalidLink(url))
                media = ExternalEngine.metadata(container.appContext, activeLink!!, key.second)
                selected = emptySet(); choices = emptyMap()
                if (media.firstOrNull()?.collectionId != null) zip = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = AppError.fromThrowable(e) }
            finally { if (request == key) busy = false }
        }
    }
}

/** Choices come only from this extraction, with per-item semantic resolutions and no 8K cap. */
@Composable
fun ExternalPreviewScreen(container: AppContainer, url: String, onBack: () -> Unit, onDownloads: () -> Unit, onSearch: (String) -> Unit = {}) {
    val link = remember(url) { ServiceLinks.parse(url) }
    val retained: ExternalPreviewState = androidx.lifecycle.viewmodel.compose.viewModel(key = "external:$url")
    var activeLink by retained::activeLink
    var rssPhotos by retained::rssPhotos
    var media by retained::media
    var selected by retained::selected
    var choices by retained::choices
    var busy by retained::busy
    var error by retained::error
    var retry by retained::retry
    var qualityOpen by retained::qualityOpen
    var zip by retained::zip
    var embedInferredLyrics by retained::embedInferredLyrics
    val scope = retained.viewModelScope
    var detailId by remember(url) { mutableStateOf<String?>(null) }
    val sharedCaption = media.filter { it.audio == null }.mapNotNull { it.caption?.takeIf(String::isNotBlank) }.distinct().singleOrNull()
    LaunchedEffect(url, retry, rssPhotos) { retained.load(container, url) }
    com.aumakua.app.ui.components.PageReloadEffect(busy) {
        if (!busy) { ExternalEngine.invalidateMetadata(); retry++ }
    }
    if (qualityOpen) VideoQualityDialog(media.filter { it.isVideo }.map {
        QualityEntry(it.id, it.title, it.resolutions(if (link?.service == ServiceLinks.Service.YOUTUBE) 360 else 1))
    }, choices, { id, edge -> choices = choices + (id to edge) }, { qualityOpen = false })
    media.firstOrNull { it.id == detailId }?.let { item ->
        AlertDialog(onDismissRequest = { detailId = null }, title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AsyncImage(item.thumbnail, null, Modifier.fillMaxWidth().heightIn(max = 300.dp), contentScale = ContentScale.Fit)
                item.caption?.let { Text(it, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                com.aumakua.app.ui.components.ThumbnailDownloadButton(container, ThumbnailMedia.from(item, item.sourceUrl ?: url))
                if (item.isVideo) TextButton({ detailId = null; qualityOpen = true }) { Text(stringResource(R.string.video_quality)) }
            } }, confirmButton = { TextButton({
                selected = if (item.id in selected) selected - item.id else selected + item.id
                detailId = null
            }) { Text(stringResource(if (item.id in selected) R.string.clear_selection else R.string.select_all)) } },
            dismissButton = { TextButton({ detailId = null }) { Text(stringResource(R.string.cancel)) } })
    }
    GlassPage(link?.service?.name ?: stringResource(R.string.preview_title), onBack, onSearch = onSearch, searchQuery = activeLink?.url ?: url, actions = {
        IconButton(onClick = { qualityOpen = true }, enabled = !busy && media.any { it.isVideo }) {
            Icon(Icons.Default.Settings, stringResource(R.string.video_quality))
        }
    }) { padding ->
        LazyVerticalGrid(columns = GridCells.Fixed(if (media.size > 1) 3 else 1),
            modifier = Modifier.fillMaxSize().testTag("external-media-grid"), contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (activeLink?.let(ServiceLinks::isPinterestBoard) == true) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = rssPhotos, onClick = { rssPhotos = true }, enabled = !busy,
                        label = { Text(stringResource(R.string.pinterest_rss_mode)) })
                    FilterChip(selected = !rssPhotos, onClick = { rssPhotos = false }, enabled = !busy,
                        label = { Text(stringResource(R.string.pinterest_full_mode)) })
                }
                if (rssPhotos) Text(stringResource(R.string.pinterest_rss_warning), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (media.firstOrNull()?.unavailableSources?.isNotEmpty() == true) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.pinterest_unavailable_references,
                    media.first().collectionExpected ?: 0L, media.first().unavailableSources.size),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (rssPhotos && media.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.pinterest_rss_count, media.first().rssListed, media.size, media.first().rssMissing))
            }
            if (busy) item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            error?.let { e -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(when (e) {
                    is AppError.ExternalAccessBlocked -> (if (e.stage.startsWith("pinterest-board-item-unavailable") ||
                        e.stage.startsWith("pinterest-board-incomplete")) stringResource(R.string.pinterest_board_not_complete)
                        else stringResource(R.string.external_access_error)) + "\n" +
                        stringResource(R.string.external_diagnostic_code, e.stage)
                    is AppError.InvalidLink -> stringResource(R.string.external_invalid_link)
                    else -> errorMessage(e)
                }, color = MaterialTheme.colorScheme.error)
                com.aumakua.app.ui.components.ReloadButton(busy, { ExternalEngine.invalidateMetadata(); retry++ })
                }
            } }
            if (media.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.aumakua.app.ui.components.SelectionActions({ selected = media.map { it.id }.toSet() },
                    { selected = emptySet() }, selected.isNotEmpty())
                media.firstOrNull()?.collectionName?.let { Text(stringResource(R.string.pinterest_board_title, it)) }
                if (media.any { it.isVideo }) Text(stringResource(R.string.external_quality_note), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (sharedCaption != null) item(span = { GridItemSpan(maxLineSpan) }) {
                var captionOpen by remember(url, sharedCaption) { mutableStateOf(true) }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { captionOpen = !captionOpen }) {
                        Text(stringResource(R.string.preview_caption_toggle) + if (captionOpen) " ▲" else " ▼")
                    }
                    if (captionOpen) Text(sharedCaption, style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(media, key = { it.id }) { item ->
                if (media.size > 1) ExternalMediaGridTile(item, item.id in selected,
                    onToggle = { selected = if (item.id in selected) selected - item.id else selected + item.id },
                    onOpen = { detailId = item.id })
                else Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row {
                            Checkbox(item.id in selected, { checked -> selected = if (checked) selected + item.id else selected - item.id })
                            Text(item.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        item.caption?.takeIf { sharedCaption == null && item.audio == null }?.let { caption ->
                            var captionOpen by remember(item.id, media.size) { mutableStateOf(media.size == 1) }
                            TextButton(onClick = { captionOpen = !captionOpen }) {
                                Text(stringResource(R.string.preview_caption_toggle) + if (captionOpen) " ▲" else " ▼")
                            }
                            if (captionOpen) Text(caption, style = MaterialTheme.typography.bodyMedium)
                        }
                        com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                            com.aumakua.app.engine.ThumbnailMedia.from(item, item.sourceUrl ?: url))
                        item.thumbnail?.let { artwork ->
                            if (item.audio != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                AsyncImage(artwork, item.title, Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f),
                                    contentScale = ContentScale.Fit)
                            } else AsyncImage(artwork, null, Modifier.fillMaxWidth().height(180.dp))
                        }
                        item.audio?.let { audio ->
                            var audioExpanded by remember(item.id) { mutableStateOf(false) }
                            Text(audio.artist, style = MaterialTheme.typography.titleSmall)
                            audio.album?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            Text(stringResource(R.string.soundcloud_source_quality), style = MaterialTheme.typography.bodySmall)
                            Box {
                                OutlinedButton({ audioExpanded = true }, enabled = !busy) {
                                    Text(choices[item.id]?.takeIf { it > 0 }?.let { "$it kbps" }
                                        ?: stringResource(R.string.soundcloud_original_best))
                                }
                                DropdownMenu(audioExpanded, { audioExpanded = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.soundcloud_original_best)) },
                                        onClick = { choices = choices + (item.id to 0); audioExpanded = false })
                                    audio.formats.mapNotNull { it.kbps }.filter { it >= 320 }.distinct().sortedDescending().forEach { bitrate ->
                                        DropdownMenuItem(text = { Text("$bitrate kbps") },
                                            onClick = { choices = choices + (item.id to bitrate); audioExpanded = false })
                                    }
                                }
                            }
                            Text(stringResource(if (audio.artworkOriginal) R.string.soundcloud_original_artwork
                                else R.string.soundcloud_available_artwork), style = MaterialTheme.typography.bodySmall)
                            item.caption?.takeIf { it.isNotBlank() }?.let { description ->
                                var infoOpen by remember(item.id) { mutableStateOf(false) }
                                TextButton({ infoOpen = !infoOpen }) {
                                    Text(stringResource(R.string.soundcloud_track_info) + if (infoOpen) " ▲" else " ▼")
                                }
                                if (infoOpen) Text(description, style = MaterialTheme.typography.bodySmall)
                            }
                            audio.lyrics?.let { lyrics ->
                                Text(stringResource(if (audio.lyricsInferred) R.string.soundcloud_likely_lyrics else R.string.soundcloud_lyrics),
                                    style = MaterialTheme.typography.labelLarge)
                                Text(lyrics, style = MaterialTheme.typography.bodySmall)
                                if (audio.lyricsInferred) Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(embedInferredLyrics, { embedInferredLyrics = it })
                                    Text(stringResource(R.string.soundcloud_embed_reviewed_lyrics), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (item.isVideo) {
                            var expanded by remember(item.id) { mutableStateOf(false) }
                            val minimum = if (link?.service == ServiceLinks.Service.YOUTUBE) 360 else 1
                            Box {
                                OutlinedButton(onClick = { expanded = true }, enabled = !busy) {
                                    Text(choices[item.id]?.takeIf { it > 0 }?.let { "$it p" } ?: stringResource(R.string.quality_highest))
                                }
                                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.quality_highest)) },
                                        onClick = { choices = choices + (item.id to 0); expanded = false })
                                    item.resolutions(minimum).forEach { edge ->
                                        val variants = item.formats.filter { it.edge == edge }
                                        val dimensions = variants.map { "${it.width}×${it.height}" }.distinct().joinToString(" / ")
                                        DropdownMenuItem(text = { Text("$edge p · $dimensions") }, onClick = {
                                            choices = choices + (item.id to edge); expanded = false
                                        })
                                    }
                                }
                            }
                            Text(stringResource(if (item.hasAudio) R.string.external_audio_combined else R.string.external_source_audio),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (media.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                com.aumakua.app.ui.components.DownloadModeControl(zip, { zip = it }, !busy)
                Button(enabled = !busy && error == null, modifier = Modifier.fillMaxWidth(), onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            DownloadLauncher.launchExternal(container, url, media.first().collectionName ?: media.first().title,
                                selected.ifEmpty { media.map { it.id }.toSet() }, choices, zip, rssPhotos, embedInferredLyrics)
                            onDownloads()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = AppError.fromThrowable(e) }
                        finally { busy = false }
                    }
                }) { Text(stringResource(if (selected.isEmpty() && rssPhotos) R.string.pinterest_rss_download
                    else if (selected.isEmpty()) R.string.preview_download_all else R.string.preview_download_selected) + if (selected.isNotEmpty()) " (${selected.size})" else "") }
                }
            }
        }
    }
}

/** Square media-first tile shared by all multi-item external previews. */
@Composable
internal fun ExternalMediaGridTile(item: ExternalMedia, selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("external-media-tile").clickable(onClick = onOpen),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            AsyncImage(item.thumbnail ?: item.directUrl, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Checkbox(selected, { onToggle() }, Modifier.align(Alignment.TopStart).size(36.dp).testTag("external-media-select"))
            if (item.isVideo) Surface(Modifier.align(Alignment.BottomEnd).padding(4.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)) {
                Text("▶", Modifier.padding(horizontal = 5.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        item.collectionSection?.takeIf { it.isNotBlank() }?.let { section ->
            Text(section, Modifier.padding(horizontal = 6.dp, vertical = 3.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
        Text(item.title, Modifier.padding(6.dp).heightIn(min = 32.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall)
    }
}
