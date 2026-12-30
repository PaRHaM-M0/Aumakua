package com.aumakua.app.ui.music

import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.GeniusLookup
import com.aumakua.app.engine.GeniusLyricsScraper
import com.aumakua.app.engine.MusicSearch
import kotlinx.coroutines.CancellationException

@Composable
fun MusicSearchScreen(container: AppContainer, query: String, onBack: () -> Unit) {
    var results by remember(query) { mutableStateOf<List<MusicSearch.Result>?>(null) }
    var filter by remember(query) { mutableStateOf<MusicSearch.Service?>(null) }
    var menu by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var geniusLyrics by remember { mutableStateOf<GeniusLyricsScraper.Lyrics?>(null) }
    var geniusLoadingId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var previewId by remember { mutableStateOf<String?>(null) }
    var preparingPreviewId by remember { mutableStateOf<String?>(null) }
    val playerRef = remember { mutableStateOf<MediaPlayer?>(null) }
    val context = LocalContext.current
    val previewError = stringResource(R.string.music_preview_unavailable)
    val geniusOpenError = stringResource(R.string.genius_open_error)
    val selectedFilterLabel = when (filter) {
        MusicSearch.Service.YOUTUBE_MUSIC -> stringResource(R.string.music_youtube_music)
        null -> stringResource(R.string.music_all)
        else -> filter?.name.orEmpty()
    }

    LaunchedEffect(query) {
        results = try {
            MusicSearch.search(container.appContext, query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }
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

    fun openGenius(track: MusicSearch.Track) {
        if (geniusLoadingId != null) return
        val link = GeniusLookup.searchUrl(track.title, track.artist)
        if (link == null || !GeniusLookup.isOfficialSearchUrl(link)) {
            message = geniusOpenError
            return
        }
        message = null
        geniusLoadingId = track.id
        scope.launch {
            val found = GeniusLyricsScraper.find(track.title, track.artist)
            geniusLoadingId = null
            if (found != null) {
                geniusLyrics = found
            } else {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                    .onFailure { message = geniusOpenError }
            }
        }
    }

    geniusLyrics?.let { lyrics ->
        AlertDialog(
            onDismissRequest = { geniusLyrics = null },
            title = { Text(lyrics.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.genius_lyrics_source, lyrics.artist),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            lyrics.text.split(Regex("\\n\\s*\\n")).filter(String::isNotBlank).forEach { section ->
                                Text(section, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lyrics.songUrl))) }
                        geniusLyrics = null
                    }) { Text(stringResource(R.string.genius_open_source_page)) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(lyrics.text))
                    geniusLyrics = null
                }) { Text(stringResource(R.string.genius_copy_lyrics)) }
            },
            dismissButton = {
                TextButton(onClick = { geniusLyrics = null }) { Text(stringResource(R.string.genius_done)) }
            },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹", style = MaterialTheme.typography.headlineMedium) }
                Text(stringResource(R.string.music_results), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    TextButton(onClick = { menu = true }, modifier = Modifier.testTag("music-filter-button")) {
                        Text(selectedFilterLabel + " ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.music_all)) },
                            onClick = { filter = null; menu = false })
                        MusicSearch.Service.entries.forEach { service ->
                            DropdownMenuItem(text = {
                                Text(if (service == MusicSearch.Service.YOUTUBE_MUSIC)
                                    stringResource(R.string.music_youtube_music) else service.name)
                            }, onClick = { filter = service; menu = false })
                        }
                    }
                }
            }
        }
        if (results == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        Surface(Modifier.fillMaxWidth().padding(top = 10.dp).testTag("genius-rights-note"), shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .48f)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.music_match_candidates_note), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.genius_lyrics_rights_notice), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        message?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp)) {
            results.orEmpty().filter { filter == null || it.service == filter }.forEach { result ->
                item(key = "provider-${result.service}") {
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(if (result.service == MusicSearch.Service.YOUTUBE_MUSIC)
                                stringResource(R.string.music_youtube_music) else result.service.name,
                                style = MaterialTheme.typography.titleSmall)
                            if (result.issue != null) Text(stringResource(when (result.issue) {
                                "spotify-authorization-required" -> R.string.music_spotify_auth
                                "youtube-music-metadata-unavailable" -> R.string.music_youtube_unavailable
                                "music-metadata-incomplete" -> R.string.music_metadata_incomplete
                                else -> R.string.music_metadata_provider_error
                            }), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                            else if (result.tracks.isEmpty()) Text(stringResource(R.string.music_no_results),
                                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                items(result.tracks, key = { "${it.service}:${it.id}:${it.url}" }) { track ->
                    MusicTrackCard(track, previewId == track.id, preparingPreviewId == track.id,
                        geniusLoading = geniusLoadingId == track.id,
                        onPreview = { if (previewId == track.id) stopPreview() else startPreview(track) },
                        onGenius = { openGenius(track) })
                }
            }
        }
    }
}

@Composable
internal fun MusicTrackCard(
    track: MusicSearch.Track,
    previewPlaying: Boolean,
    previewLoading: Boolean,
    geniusLoading: Boolean,
    onPreview: () -> Unit,
    onGenius: () -> Unit,
) {
    val border = when (track.service) {
        MusicSearch.Service.SOUNDCLOUD -> Color(0xFFFF6A18)
        MusicSearch.Service.SPOTIFY -> Color(0xFF1DB954)
        MusicSearch.Service.DEEZER -> Color(0xFFA238FF)
        MusicSearch.Service.YOUTUBE_MUSIC -> Color(0xFFFF0033)
    }
    Surface(shape = RoundedCornerShape(22.dp), border = BorderStroke(.8.dp, border.copy(alpha = .42f)),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().testTag("music-track-${track.service.name.lowercase()}-${track.id}")) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(track.cover, null, Modifier.size(56.dp), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    Text(if (track.artist.isBlank()) stringResource(R.string.music_artist_unknown) else track.artist,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(when (track.service) {
                        MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.SPOTIFY, MusicSearch.Service.YOUTUBE_MUSIC -> R.string.music_metadata_only
                        MusicSearch.Service.DEEZER -> if (track.previewUrl != null) R.string.music_preview_note else R.string.music_preview_no_source
                    }), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (track.service == MusicSearch.Service.DEEZER) {
                TextButton(onClick = onPreview, enabled = track.previewUrl != null,
                    modifier = Modifier.fillMaxWidth().testTag("music-preview-${track.id}")) {
                    Text(stringResource(when {
                        previewLoading -> R.string.music_preview_loading
                        previewPlaying -> R.string.music_preview_stop
                        track.previewUrl == null -> R.string.music_preview_no_source_action
                        else -> R.string.music_preview_play
                    }), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(onClick = onGenius, enabled = !geniusLoading,
                modifier = Modifier.fillMaxWidth().testTag("genius-link-${track.id}")) {
                Text(stringResource(if (geniusLoading) R.string.genius_loading_lyrics else R.string.genius_open_search),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
