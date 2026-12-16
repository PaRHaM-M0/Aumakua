package com.aumakua.app.ui.music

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import kotlinx.coroutines.*

@Composable
fun MusicSearchScreen(container: AppContainer, query: String, onBack: () -> Unit,
    onDownloads: () -> Unit, onPreview: (String) -> Unit) {
    var results by remember(query) { mutableStateOf<List<MusicSearch.Result>?>(null) }
    var filter by remember { mutableStateOf<MusicSearch.Service?>(null) }
    var menu by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val providerError = stringResource(R.string.music_provider_unavailable)
    LaunchedEffect(query) { results = MusicSearch.search(container.appContext, query) }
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
                    Surface(shape = RoundedCornerShape(18.dp), border = BorderStroke(.6.dp, border.copy(alpha = .38f)),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = busyId == null) {
                            if (track.service != MusicSearch.Service.SOUNDCLOUD) {
                                // Never enqueue the API's 30-second preview as a complete song.
                                message = providerError
                            } else {
                                busyId = track.url; message = null
                                scope.launch {
                                    try {
                                        val link = ServiceLinks.parse(track.url) ?: error("Invalid music link")
                                        val media = ExternalEngine.metadata(container.appContext, link)
                                        if (media.any { it.audio?.lyricsInferred == true }) onPreview(track.url)
                                        else {
                                            com.aumakua.app.work.DownloadLauncher.launchExternal(container, track.url,
                                                track.title, media.map { it.id }.toSet(), emptyMap(), false)
                                            onDownloads()
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { message = providerError }
                                    finally { busyId = null }
                                }
                            }
                        }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AsyncImage(track.cover, null, Modifier.size(64.dp), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(if (track.service == MusicSearch.Service.SOUNDCLOUD)
                                    R.string.music_check_full else R.string.music_metadata_only), style = MaterialTheme.typography.labelSmall)
                            }
                            if (busyId == track.url) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}
