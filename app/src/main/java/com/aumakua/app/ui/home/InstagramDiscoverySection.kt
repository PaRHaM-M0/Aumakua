package com.aumakua.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.InstagramDiscovery
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Authenticated, debounced discovery. No anonymous autocomplete request storm. */
@Composable
internal fun InstagramDiscoverySection(container: AppContainer, onProfile: (String) -> Unit, onDownloads: () -> Unit, query: String) {
    val account = container.session.userId()
    val loggedIn = container.session.isLoggedIn()
    val searchable = query.trim().length >= 2 && !query.contains('/') && !query.contains(':') &&
        (loggedIn || com.aumakua.app.engine.LinkParser.looksLikeUsername(query.trim().removePrefix("@")) != null)
    var results by remember(account) { mutableStateOf(emptyList<InstagramDiscovery.User>()) }
    var reels by remember(account) { mutableStateOf(emptyList<InstagramDiscovery.Reel>()) }
    var searchBusy by remember { mutableStateOf(false) }
    var trayBusy by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<AppError?>(null) }
    var trayError by remember { mutableStateOf<AppError?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var searchRetry by remember { mutableIntStateOf(0) }
    var owner by remember { mutableStateOf<InstagramDiscovery.User?>(null) }
    var stories by remember { mutableStateOf<List<SessionApi.StoryItem>?>(null) }
    var storyError by remember { mutableStateOf<AppError?>(null) }
    var queueBusy by remember { mutableStateOf(false) }
    var blockedUntil by remember(account) { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    com.aumakua.app.ui.components.PageReloadEffect(trayBusy || searchBusy) { refresh++; searchRetry++ }
    LaunchedEffect(account, refresh) {
        if (!loggedIn) return@LaunchedEffect
        trayBusy = true
        trayError = null
        try { reels = withContext(Dispatchers.IO) { container.sessionApi.followingStoryTray() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { trayError = AppError.fromThrowable(e) }
        finally { trayBusy = false }
    }
    LaunchedEffect(account, query, searchRetry) {
        results = emptyList()
        searchError = null
        searchBusy = false
        if (!searchable) return@LaunchedEffect
        searchBusy = true
        delay(500)
        if (System.currentTimeMillis() < blockedUntil) {
            searchError = AppError.RateLimited
            searchBusy = false
            return@LaunchedEffect
        }
        searchBusy = true
        try { results = withContext(Dispatchers.IO) {
            if (loggedIn) container.sessionApi.searchUsers(query)
            else {
                val name = com.aumakua.app.engine.LinkParser.looksLikeUsername(query.trim().removePrefix("@"))
                if (name == null) emptyList() else container.sessionApi.profileByUsername(name).let {
                    listOf(InstagramDiscovery.User(it.id, it.username, it.fullName.orEmpty(), it.avatarUrl))
                }
            }
        } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            searchError = AppError.fromThrowable(e)
            if (searchError is AppError.RateLimited) blockedUntil = System.currentTimeMillis() + 60_000
        } finally { searchBusy = false }
    }
    LaunchedEffect(owner) {
        stories = null
        storyError = null
        val user = owner ?: return@LaunchedEffect
        try { stories = withContext(Dispatchers.IO) { container.sessionApi.followedStories(user.id, user.username) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { storyError = AppError.fromThrowable(e) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (loggedIn) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_following_stories), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { refresh++ }, enabled = !trayBusy) { Text(stringResource(R.string.home_refresh)) }
        }
        if (trayBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        trayError?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
        if (!trayBusy && trayError == null && reels.isEmpty()) Text(stringResource(R.string.home_no_stories))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(reels, key = { it.user.id }) { reel ->
                Column(Modifier.width(76.dp).clickable { owner = reel.user }, horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(reel.user.avatar, null, Modifier.size(64.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(4.dp).clip(CircleShape))
                    Text(reel.user.username, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        }
        if (searchBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        searchError?.let {
            Text(errorMessage(it), color = MaterialTheme.colorScheme.error)
            com.aumakua.app.ui.components.ReloadButton(searchBusy, { searchRetry++ })
        }
        if (searchable && !searchBusy && searchError == null && results.isEmpty()) {
            Text(stringResource(R.string.home_no_people), style = MaterialTheme.typography.bodySmall)
        }
        // Scrollable result viewport keeps the Home page bounded even for a large response.
        if (results.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(results.size, key = { results[it].id }) { index ->
                val user = results[index]
                Row(Modifier.fillMaxWidth().clickable { onProfile("https://www.instagram.com/${user.username}/") }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(user.avatar, null, Modifier.size(44.dp).clip(CircleShape))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(user.username, style = MaterialTheme.typography.titleSmall)
                        if (user.name.isNotBlank()) Text(user.name, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    owner?.let { user ->
        AlertDialog(onDismissRequest = { if (!queueBusy) owner = null }, title = { Text("@${user.username}") },
            text = {
                Column {
                    storyError?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
                    if (stories == null && storyError == null) CircularProgressIndicator()
                    if (stories?.isEmpty() == true) Text(stringResource(R.string.home_no_stories))
                    stories?.let { list ->
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list, key = { it.mediaId }) { item ->
                                Column(Modifier.width(150.dp)) {
                                    AsyncImage(item.imageUrl, null, Modifier.fillMaxWidth().height(220.dp))
                                    Text(stringResource(if (item.isVideo) R.string.preview_type_video else R.string.preview_type_image))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !queueBusy && !stories.isNullOrEmpty(), onClick = {
                    val list = stories ?: return@TextButton
                    queueBusy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val posts = list.map { container.sessionApi.storyAsPost(user.username, it) }
                                DownloadLauncher.launch(container, DownloadLauncher.Request(posts = posts, title = user.username,
                                    source = "https://www.instagram.com/stories/${user.username}/", kind = "GROUP",
                                    mode = DownloadWorker.MODE_FILES, quality = container.settings.defaultQuality, notify = false))
                            }
                            owner = null
                            onDownloads()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { storyError = AppError.fromThrowable(e) }
                        finally { queueBusy = false }
                    }
                }) { Text(stringResource(R.string.preview_download_all)) }
            }, dismissButton = { TextButton(onClick = { owner = null }, enabled = !queueBusy) { Text(stringResource(R.string.cancel)) } })
    }
}
