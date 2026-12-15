package com.aumakua.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InstagramDiscoverySection(container: AppContainer, onProfile: (String) -> Unit, onDownloads: () -> Unit, query: String, tray: Boolean = true) {
    val account = container.session.userId()
    val loggedIn = container.session.isLoggedIn()
    val searchable = query.trim().length >= 2 && !query.contains('/') && !query.contains(':')
    var results by remember(account) { mutableStateOf(emptyList<InstagramDiscovery.User>()) }
    var reels by remember(account) { mutableStateOf(container.homeStories.cached(account)) }
    var hidden by remember { mutableStateOf(container.settings.hiddenProfiles) }
    var menu by remember { mutableStateOf<InstagramDiscovery.User?>(null) }
    var searchBusy by remember { mutableStateOf(false) }
    var trayBusy by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<AppError?>(null) }
    var trayError by remember { mutableStateOf<AppError?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var manualRefresh by remember { mutableStateOf(false) }
    var searchRetry by remember { mutableIntStateOf(0) }
    var owner by remember { mutableStateOf<InstagramDiscovery.User?>(null) }
    var stories by remember { mutableStateOf<List<SessionApi.StoryItem>?>(null) }
    var selectedStories by remember(owner?.id) { mutableStateOf(emptySet<String>()) }
    var detailStory by remember(owner?.id) { mutableStateOf<SessionApi.StoryItem?>(null) }
    var storyError by remember { mutableStateOf<AppError?>(null) }
    var queueBusy by remember { mutableStateOf(false) }
    var autoDownload by remember { mutableStateOf(false) }
    var blockedUntil by remember(account) { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    fun enqueue(user: InstagramDiscovery.User, list: List<SessionApi.StoryItem>) {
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
    }
    LaunchedEffect(stories, autoDownload) {
        if (autoDownload && stories != null && !queueBusy) {
            autoDownload = false
            val current = owner
            if (current != null && !stories.isNullOrEmpty()) enqueue(current, stories!!)
        }
    }

    if (tray) com.aumakua.app.ui.components.PageReloadEffect(trayBusy || searchBusy) { manualRefresh = true; refresh++; searchRetry++ }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle, tray) {
        var registering = true
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (!registering && tray && event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                hidden = container.settings.hiddenProfiles
                if (container.homeStories.due(account)) refresh++
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        registering = false
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(account, refresh, tray) {
        if (!loggedIn || !tray || account == null) return@LaunchedEffect
        trayBusy = true
        trayError = null
        try { reels = withContext(Dispatchers.IO) { container.homeStories.refresh(account, container.sessionApi,
            force = manualRefresh) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { trayError = AppError.fromThrowable(e) }
        finally { trayBusy = false; manualRefresh = false }
    }
    LaunchedEffect(account, tray) {
        if (!tray || account == null) return@LaunchedEffect
        while (true) { delay(60_000); if (container.homeStories.due(account, entry = false)) refresh++ }
    }
    LaunchedEffect(account, query, searchRetry) {
        results = emptyList()
        searchError = null
        searchBusy = false
        if (!searchable || tray) return@LaunchedEffect
        searchBusy = true
        delay(300)
        if (System.currentTimeMillis() < blockedUntil) {
            searchError = AppError.RateLimited
            searchBusy = false
            return@LaunchedEffect
        }
        searchBusy = true
        try { results = withContext(Dispatchers.IO) {
            container.sessionApi.searchUsers(query)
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
        if (loggedIn && tray) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_following_stories), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { manualRefresh = true; refresh++ }, enabled = !trayBusy) { Text(stringResource(R.string.home_refresh)) }
        }
        if (trayBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        trayError?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
        if (!trayBusy && trayError == null && reels.isEmpty()) Text(stringResource(R.string.home_no_stories))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(reels.filterNot { it.user.username.lowercase(java.util.Locale.ROOT) in hidden }, key = { it.user.id }) { reel ->
                Column(Modifier.width(76.dp).combinedClickable(onClick = { stories = null; autoDownload = false; owner = reel.user }, onLongClick = { menu = reel.user }), horizontalAlignment = Alignment.CenterHorizontally) {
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
        if (!tray && searchable && !searchBusy && searchError == null && results.isEmpty()) {
            Text(stringResource(R.string.home_no_people), style = MaterialTheme.typography.bodySmall)
        }
        // Scrollable result viewport keeps the Home page bounded even for a large response.
        if (results.isNotEmpty()) androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(results.size, key = { results[it].id }) { index ->
                val user = results[index]
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().clickable { onProfile("https://www.instagram.com/${user.username}/") }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(user.avatar, null, Modifier.size(44.dp).clip(CircleShape))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(user.username, style = MaterialTheme.typography.titleSmall)
                        if (user.name.isNotBlank()) Text(user.name, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(user.followers?.let { java.text.NumberFormat.getIntegerInstance().format(it) } ?: "—",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 8.dp))
                }
                }
            }
        }
    }
    menu?.let { user ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { menu = null }) {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TextButton({ hidden = hidden + user.username.lowercase(java.util.Locale.ROOT); container.settings.hiddenProfiles = hidden; menu = null },
                        Modifier.fillMaxWidth()) { Text(stringResource(R.string.hide_owner)) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                    TextButton({ menu = null; onProfile("https://www.instagram.com/${user.username}/") },
                        Modifier.fillMaxWidth()) { Text(stringResource(R.string.open_profile)) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                    TextButton({ menu = null; stories = null; autoDownload = true; owner = user },
                        Modifier.fillMaxWidth()) { Text(stringResource(R.string.preview_download_all)) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("@${user.username}", modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium)
                        IconButton({ menu = null }) {
                            Icon(Icons.Default.Close, stringResource(R.string.close), Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
    owner?.let { user ->
        if (detailStory != null) {
            com.aumakua.app.ui.components.StoryPreviewDialog(container, user.username, detailStory!!,
                onDismiss = { detailStory = null }, onProfile = { username -> owner = null; onProfile("https://www.instagram.com/$username/") },
                onDownload = { detailStory?.let { enqueue(user, listOf(it)) } })
        } else {
            androidx.compose.ui.window.Dialog(onDismissRequest = { if (!queueBusy) owner = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                val maxHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .82f
                Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(.94f).heightIn(min = 180.dp, max = maxHeight),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), tonalElevation = 6.dp) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        storyError?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
                        if (stories == null && storyError == null) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        if (stories?.isEmpty() == true) Text(stringResource(R.string.home_no_stories))
                        stories?.let { list ->
                            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(list.size, key = { list[it].mediaId }) { index ->
                                    val item = list[index]
                                    val selected = item.mediaId in selectedStories
                                    fun toggle() { selectedStories = if (selected) selectedStories - item.mediaId else selectedStories + item.mediaId }
                                    Card(Modifier.fillMaxWidth().aspectRatio(1f).combinedClickable(
                                        onClick = { detailStory = item },
                                        onLongClick = { toggle() }),
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
                                        Box(Modifier.fillMaxSize()) {
                                            AsyncImage(item.imageUrl, stringResource(if (item.isVideo) R.string.preview_type_video else R.string.preview_type_image),
                                                Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                            if (item.isVideo) Text("▶", Modifier.align(Alignment.Center), color = androidx.compose.ui.graphics.Color.White)
                                            if (selectedStories.isNotEmpty()) Checkbox(selected, { toggle() },
                                                Modifier.align(Alignment.TopStart).size(36.dp))
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
                        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ owner = null; onProfile("https://www.instagram.com/${user.username}/") },
                                    Modifier.weight(1f), enabled = !queueBusy, contentPadding = PaddingValues(horizontal = 2.dp)) {
                                    Text("@${user.username}", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                Button(enabled = !queueBusy && !stories.isNullOrEmpty(), onClick = {
                                    val list = stories.orEmpty().filter { selectedStories.isEmpty() || it.mediaId in selectedStories }
                                    if (list.isNotEmpty()) enqueue(user, list)
                                }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Text(stringResource(if (selectedStories.isEmpty()) R.string.preview_download_all else R.string.preview_download_selected) + if (selectedStories.isNotEmpty()) " (${selectedStories.size})" else "",
                                        maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                    IconButton({ owner = null }, enabled = !queueBusy) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
