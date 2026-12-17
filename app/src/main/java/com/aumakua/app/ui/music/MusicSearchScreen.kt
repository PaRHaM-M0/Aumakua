package com.aumakua.app.ui.music

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import kotlinx.coroutines.*

private data class LowerQualityRequest(val url: String, val title: String, val mediaId: String, val kbps: Int)

@Composable
internal fun SoundCloudLowerTierDialog(kbps: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    AlertDialog(
        modifier = Modifier.testTag("soundcloud-lower-tier-dialog"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.music_lower_quality_title)) },
        text = { Text(stringResource(R.string.music_lower_quality_message, kbps), Modifier.testTag("soundcloud-lower-tier-message")) },
        confirmButton = {
            TextButton(modifier = Modifier.testTag("soundcloud-lower-tier-confirm"), onClick = { onConfirm(kbps) }) {
                Text(stringResource(R.string.music_lower_quality_download, kbps))
            }
        },
        dismissButton = {
            TextButton(modifier = Modifier.testTag("soundcloud-lower-tier-cancel"), onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

@Composable
fun MusicSearchScreen(container: AppContainer, query: String, onBack: () -> Unit,
    onDownloads: () -> Unit) {
    var results by remember(query) { mutableStateOf<List<MusicSearch.Result>?>(null) }
    var filter by remember { mutableStateOf<MusicSearch.Service?>(null) }
    var menu by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var previewId by remember { mutableStateOf<String?>(null) }
    var preparingPreviewId by remember { mutableStateOf<String?>(null) }
    var lowerQualityRequest by remember { mutableStateOf<LowerQualityRequest?>(null) }
    val playerRef = remember { mutableStateOf<MediaPlayer?>(null) }
    val scope = rememberCoroutineScope()
    val providerError = stringResource(R.string.music_provider_unavailable)
    val qualityError = stringResource(R.string.music_quality_unavailable)
    val previewError = stringResource(R.string.music_preview_unavailable)
    LaunchedEffect(query) { results = MusicSearch.search(container.appContext, query) }
    DisposableEffect(Unit) {
        onDispose {
            playerRef.value?.let { runCatching { it.stop() }; runCatching { it.release() } }
            playerRef.value = null
        }
    }

    fun stopPreview() {
        val current = playerRef.value
        playerRef.value = null
        previewId = null
        preparingPreviewId = null
        if (current != null) {
            runCatching { if (current.isPlaying) current.stop() }
            runCatching { current.release() }
        }
    }

    fun startPreview(track: MusicSearch.Track) {
        val url = track.previewUrl?.takeIf(MusicSearch::isValidDeezerPreview)
        if (url == null) { message = previewError; return }
        stopPreview()
        message = null
        val player = MediaPlayer()
        playerRef.value = player
        previewId = track.id
        preparingPreviewId = track.id
        player.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        player.setOnPreparedListener {
            if (playerRef.value === player) {
                preparingPreviewId = null
                runCatching { player.start() }.onFailure {
                    message = previewError
                    stopPreview()
                }
            } else runCatching { player.release() }
        }
        player.setOnCompletionListener {
            if (playerRef.value === player) stopPreview() else runCatching { player.release() }
        }
        player.setOnErrorListener { _, _, _ ->
            if (playerRef.value === player) {
                message = previewError
                stopPreview()
            } else runCatching { player.release() }
            true
        }
        try {
            player.setDataSource(url)
            player.prepareAsync()
        } catch (_: Exception) {
            message = previewError
            stopPreview()
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 2.dp) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹", style = MaterialTheme.typography.headlineMedium) }
                Text(stringResource(R.string.music_results), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Box {
                    TextButton(onClick = { menu = true }) { Text((filter?.name ?: stringResource(R.string.music_all)) + " ▾") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.music_all)) }, onClick = { filter = null; menu = false })
                        MusicSearch.Service.entries.forEach { service -> DropdownMenuItem(text = { Text(service.name) },
                            onClick = { filter = service; menu = false }) }
                    }
                }
            }
        }
        if (results == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            results.orEmpty().filter { filter == null || it.service == filter }.forEach { result ->
                item {
                    Text(result.service.name, style = MaterialTheme.typography.labelLarge)
                    if (result.issue != null) Text(stringResource(if (result.issue == "spotify-authorization-required")
                        R.string.music_spotify_auth else R.string.music_provider_unavailable), style = MaterialTheme.typography.bodySmall)
                    else if (result.tracks.isEmpty()) Text(stringResource(R.string.music_no_results))
                }
                items(result.tracks, key = { "${it.service}:${it.id}:${it.url}" }) { track ->
                    val border = when (track.service) {
                        MusicSearch.Service.SOUNDCLOUD -> Color(0xFFFF6A18)
                        MusicSearch.Service.SPOTIFY -> Color(0xFF1DB954)
                        MusicSearch.Service.DEEZER -> Color(0xFFA238FF)
                    }
                    val isSoundCloud = track.service == MusicSearch.Service.SOUNDCLOUD
                    Surface(shape = RoundedCornerShape(18.dp), border = BorderStroke(.6.dp, border.copy(alpha = .38f)),
                        modifier = Modifier.fillMaxWidth().then(if (isSoundCloud) Modifier.clickable(enabled = busyId == null) {
                            stopPreview()
                            busyId = track.url; message = null
                            scope.launch {
                                try {
                                    val link = ServiceLinks.parse(track.url) ?: error("Invalid music link")
                                    val media = ExternalEngine.metadata(container.appContext, link)
                                    require(media.isNotEmpty()) { "No downloadable media was listed" }
                                    val single = media.singleOrNull()
                                    val audio = single?.audio
                                    if (single != null && audio != null && runCatching { audio.select() }.isFailure) {
                                        val lower = audio.selectExplicitLowerTier()
                                        if (lower != null) {
                                            lowerQualityRequest = LowerQualityRequest(track.url, track.title, single.id, lower.kbps!!)
                                        } else message = qualityError
                                        return@launch
                                    }
                                    com.aumakua.app.work.DownloadLauncher.launchExternal(container, track.url,
                                        track.title, media.map { it.id }.toSet(), emptyMap(), false)
                                    onDownloads()
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { message = providerError }
                                finally { busyId = null }
                            }
                        } else Modifier)) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AsyncImage(track.cover, null, Modifier.size(64.dp), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(when (track.service) {
                                    MusicSearch.Service.SOUNDCLOUD -> R.string.music_check_full
                                    MusicSearch.Service.DEEZER -> if (track.previewUrl != null) R.string.music_preview_note else R.string.music_preview_no_source
                                    MusicSearch.Service.SPOTIFY -> R.string.music_metadata_only
                                }), style = MaterialTheme.typography.labelSmall)
                            }
                            when (track.service) {
                                MusicSearch.Service.SOUNDCLOUD -> if (busyId == track.url)
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                MusicSearch.Service.DEEZER -> TextButton(onClick = {
                                    if (previewId == track.id) stopPreview() else startPreview(track)
                                }, enabled = busyId == null && track.previewUrl != null) {
                                    Text(stringResource(when {
                                        preparingPreviewId == track.id -> R.string.music_preview_loading
                                        previewId == track.id -> R.string.music_preview_stop
                                        track.previewUrl == null -> R.string.music_preview_no_source_action
                                        else -> R.string.music_preview_play
                                    }), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                MusicSearch.Service.SPOTIFY -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
    lowerQualityRequest?.let { request ->
        SoundCloudLowerTierDialog(kbps = request.kbps, onDismiss = { lowerQualityRequest = null }) { selectedKbps ->
            lowerQualityRequest = null
            busyId = request.url
            scope.launch {
                try {
                    com.aumakua.app.work.DownloadLauncher.launchExternal(container, request.url,
                        request.title, setOf(request.mediaId), mapOf(request.mediaId to selectedKbps), false)
                    onDownloads()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = providerError }
                finally { busyId = null }
            }
        }
    }
}
