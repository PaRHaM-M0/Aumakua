package com.aumakua.app.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aumakua.app.ui.preview.VideoQualityDialog
import com.aumakua.app.ui.preview.QualityEntry
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BrowserRetainedState : androidx.lifecycle.ViewModel() {
    data class Feed(val posts: List<PostInfo>, val next: String?, val visited: Set<String>)
    val feeds = mutableMapOf<String, Feed>()
    var profile by mutableStateOf<SessionApi.Profile?>(null)
    var posts by mutableStateOf(emptyList<PostInfo>())
    var highlights by mutableStateOf(emptyList<SessionApi.Highlight>())
    var collections by mutableStateOf(emptyList<SessionApi.SavedCollection>())
    var selected by mutableStateOf(emptySet<Int>())
    var busy by mutableStateOf(false)
    var fetchGeneration by mutableIntStateOf(0)
    var retryAppend by mutableStateOf(false)
    var retryCursor by mutableStateOf<String?>(null)
    var nextPostsCursor by mutableStateOf<String?>(null)
    val visitedPostCursors = mutableSetOf<String>()
    var fetchJob by mutableStateOf<kotlinx.coroutines.Job?>(null)
    var error by mutableStateOf<AppError?>(null)
    var tab by mutableStateOf("posts")
    var collectionId by mutableStateOf<String?>(null)
    var collectionName by mutableStateOf("")
    var avatarOpen by mutableStateOf(false)
    var qualityOpen by mutableStateOf(false)
    var qualityChoices by mutableStateOf(emptyMap<String, Int>())
    var loggedIn by mutableStateOf(false)
    var initialized = false
    var viewerId: String? = null
    var loadedUsername: String? = null
}

/** Profile and saved-collection browser. Public profile/posts are attempted without login;
 * protected endpoints are only requested after the user chooses that content type. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BrowserScreen(
    container: AppContainer,
    username: String?,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onPreview: (String) -> Unit,
    onMonitor: (String) -> Unit,
    onDownloads: () -> Unit,
    api: SessionApi = container.sessionApi,
    gridImageLoader: coil.ImageLoader? = null,
) {
    val retained: BrowserRetainedState = androidx.lifecycle.viewmodel.compose.viewModel()
    val scope = retained.viewModelScope
    val favorites by container.favorites.profiles.collectAsStateWithLifecycle()
    var profile by retained::profile
    LaunchedEffect(profile?.username, profile?.followerCount) {
        profile?.let { container.favorites.updateMetadata(it.username, it.followerCount) }
    }
    var groupZip by androidx.compose.runtime.saveable.rememberSaveable(username) { mutableStateOf(true) }
    var posts by retained::posts
    var highlights by retained::highlights
    var collections by retained::collections
    var selected by retained::selected
    var busy by retained::busy
    var fetchGeneration by retained::fetchGeneration
    var retryAppend by retained::retryAppend
    var retryCursor by retained::retryCursor
    var nextPostsCursor by retained::nextPostsCursor
    val visitedPostCursors = retained.visitedPostCursors
    var fetchJob by retained::fetchJob
    var error by retained::error
    var tab by retained::tab
    var collectionId by retained::collectionId
    var collectionName by retained::collectionName
    var avatarOpen by retained::avatarOpen
    var qualityOpen by retained::qualityOpen
    var qualityChoices by retained::qualityChoices
    fun key(post: PostInfo, index: Int) = "${post.mediaId ?: post.permalink}:$index"
    var loggedIn by retained::loggedIn
    val sessionLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(sessionLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) loggedIn = container.session.isLoggedIn()
        }
        sessionLifecycle.lifecycle.addObserver(observer)
        loggedIn = container.session.isLoggedIn()
        onDispose { sessionLifecycle.lifecycle.removeObserver(observer) }
    }

    fun fetch(kind: String, id: String? = null, append: Boolean = false) {
        if (busy) return
        if (tab != kind && tab in setOf("posts", "reels") && posts.isNotEmpty())
            retained.feeds[tab] = BrowserRetainedState.Feed(posts, nextPostsCursor, visitedPostCursors.toSet())
        if (tab != kind && kind in setOf("posts", "reels") && !append) {
            retained.feeds[kind]?.let { saved ->
                tab = kind; posts = saved.posts; nextPostsCursor = saved.next
                visitedPostCursors.clear(); visitedPostCursors.addAll(saved.visited)
                selected = emptySet(); highlights = emptyList(); error = null
                return
            }
        }
        tab = kind
        retryAppend = append
        retryCursor = id
        if (!append) {
            selected = emptySet()
            posts = emptyList()
            nextPostsCursor = null
            visitedPostCursors.clear()
        }
        highlights = emptyList()
        error = null
        busy = true
        val generation = ++fetchGeneration
        fetchJob = scope.launch {
            try {
                kotlinx.coroutines.coroutineScope {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        "posts", "reels", "profile" -> {
                            val p = if (kind == "posts" || kind == "reels") profile ?: api.profileByUsername(username!!)
                                else api.profileByUsername(username!!)
                            withContext(Dispatchers.Main) { profile = p }
                            if (kind == "profile" && p.privacyKnown) {
                                // Enrichment must not discard an already usable header on refusal.
                                try {
                                    val enriched = api.enrichProfile(p)
                                    withContext(Dispatchers.Main) { profile = enriched }
                                } catch (e: AppError) { withContext(Dispatchers.Main) { error = e } }
                            }
                            if (kind in setOf("posts", "reels") && !p.privacyKnown) throw AppError.PublicAccessBlocked("privacy-not-confirmed")
                            if (kind in setOf("posts", "reels")) {
                                var cursor = if (append) id else null
                                var received = 0
                                var pages = 0
                                do {
                                    val page = api.profilePostsPage(p, cursor, reels = kind == "reels")
                                    pages++
                                    withContext(Dispatchers.Main) {
                                        if (page.nextCursor != null && !visitedPostCursors.add(page.nextCursor))
                                            throw AppError.PublicAccessBlocked("profile-browser-cursor-repeated")
                                        posts = (posts + page.posts).distinctBy { it.mediaId ?: it.permalink }
                                        nextPostsCursor = page.nextCursor
                                    }
                                    received += page.posts.size
                                    cursor = page.nextCursor
                                } while (cursor != null && received < 100 && pages < 20)

                            }
                        }
                        "stories" -> {
                            val media = api.activeStories(username!!).map {
                                api.storyAsPost(username, it)
                            }
                            withContext(Dispatchers.Main) { posts = media }
                        }
                        "highlights" -> {
                            val result = api.highlights(username!!)
                            withContext(Dispatchers.Main) { highlights = result }
                        }
                        "highlight" -> {
                            val media = api.highlightMedia(id!!, usernameHint = username)
                            withContext(Dispatchers.Main) { posts = media }
                        }
                        "collections" -> {
                            // All saved is an independent route; a folder-list failure must
                            // not remove the user's ability to open their saved posts.
                            if (container.session.isLoggedIn()) withContext(Dispatchers.Main) {
                                collections = listOf(SessionApi.SavedCollection("all", "", 0))
                            }
                            val result = api.savedCollections()
                            withContext(Dispatchers.Main) { collections = result }
                        }
                        "collection" -> {
                            val media = api.collectionPosts(id!!)
                            withContext(Dispatchers.Main) { posts = media }
                        }
                    }
                }
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) { error = AppError.Network }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = AppError.fromThrowable(e) }
            finally { if (generation == fetchGeneration) busy = false }
        }
    }

    fun download(media: List<PostInfo>, zip: Boolean) {
        if (media.isEmpty() || busy) return
        busy = true
        scope.launch {
            try {
                DownloadLauncher.launch(container, DownloadLauncher.Request(
                    posts = withContext(Dispatchers.IO) {
                        media.map { post -> if (post.mediaId?.startsWith("avatar:") == true && profile != null)
                            api.avatarMedia(profile!!) else post }.map { post -> post.copy(items = post.items.map { item ->
                            val edge = qualityChoices[key(post, item.index)] ?: 0
                            if (!item.isVideo || edge == 0) item else item.copy(videoVariants = item.videoVariants.filter { v ->
                                (if (v.width > 0 && v.height > 0) minOf(v.width, v.height) else maxOf(v.width, v.height)) == edge
                            })
                        }) }
                    },
                    title = collectionName.ifBlank { username ?: "Saved" },
                    source = username?.let { "https://www.instagram.com/$it/" } ?: "https://www.instagram.com/",
                    kind = if (zip) "ZIP" else "GROUP",
                    mode = if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES,
                    quality = if (qualityChoices.isNotEmpty()) com.aumakua.app.core.SettingsRepository.Quality.HIGHEST
                        else container.settings.defaultQuality, notify = true,
                ))
                onDownloads()
            } catch (e: Exception) { error = AppError.fromThrowable(e) }
            finally { busy = false }
        }
    }


    var accountChoice by remember { mutableStateOf(false) }
    if (accountChoice) com.aumakua.app.ui.login.LoginAccessChoice(onUseAccount = {
        container.settings.publicAccountUserId = container.session.userId()
        accountChoice = false; fetch(tab)
    }, onKeepGuest = {
        container.settings.publicAccountUserId = null
        accountChoice = false; fetch(tab)
    })
    var categoriesOpen by remember { mutableStateOf(false) }
    if (categoriesOpen) profile?.let { p ->
        com.aumakua.app.ui.components.FavoriteCategoriesDialog(container.favorites,
            com.aumakua.app.data.FavoritesRepository.Profile(p.username, p.fullName ?: p.username, p.avatarUrl, followers = p.followerCount)) { categoriesOpen = false }
    }
    if (avatarOpen) com.aumakua.app.ui.components.AvatarPreviewDialog(
        imageUrl = profile?.avatarUrl, onDismiss = { avatarOpen = false },
        onDownload = { profile?.let { download(listOf(com.aumakua.app.engine.ProfileMedia.avatar(it)), false) } },
        downloadEnabled = !busy && profile?.avatarUrl != null,
        downloadContent = {
            profile?.let { p -> com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                p.takeIf { it.avatarUrl != null }?.let { com.aumakua.app.engine.ProfileMedia.avatar(it) },
                label = stringResource(R.string.download_short), prepare = { api.avatarMedia(p) }) }
        })


    com.aumakua.app.ui.components.PageReloadEffect(busy) {
        if (!busy) {
            scope.launch {
                withContext(Dispatchers.IO) { api.invalidateProfile(username) }
                fetch(tab, if (retryAppend) retryCursor else collectionId, append = retryAppend)
            }
        }
    }
    var confirmLogout by remember { mutableStateOf(false) }
    if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false },
        title = { Text(stringResource(R.string.login_logout)) },
        text = { Text(stringResource(R.string.login_logout_confirm)) },
        confirmButton = { TextButton(onClick = {
            fetchJob?.cancel(); fetchGeneration++; busy = false
            retained.feeds.clear()
            container.logout(); loggedIn = false; profile = null; posts = emptyList(); highlights = emptyList(); collections = emptyList()
            confirmLogout = false
        }) { Text(stringResource(R.string.login_logout)) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.no)) } })

    LaunchedEffect(username, loggedIn) {
        val viewer = container.session.userId()
        if (!retained.initialized || retained.viewerId != viewer ||
            !retained.loadedUsername.equals(username, true)) {
            if (retained.initialized) {
                fetchJob?.cancel(); fetchGeneration++; busy = false
                retained.feeds.clear()
                profile = null; posts = emptyList(); highlights = emptyList(); collections = emptyList()
                selected = emptySet(); nextPostsCursor = null; visitedPostCursors.clear()
                qualityChoices = emptyMap(); collectionId = null; collectionName = ""; avatarOpen = false
            }
            retained.initialized = true; retained.viewerId = viewer; retained.loadedUsername = username
            fetch(if (username == null) "collections" else "posts")
        }
    }
    if (qualityOpen) VideoQualityDialog(posts.flatMap { post -> post.items.filter { it.isVideo }.map { item ->
        QualityEntry(key(post, item.index), "${post.ownerUsername} · #${item.index}", item.videoVariants.map { v ->
            if (v.width > 0 && v.height > 0) minOf(v.width, v.height) else maxOf(v.width, v.height)
        }.filter { it > 0 })
    } }, qualityChoices, { id, edge -> qualityChoices = qualityChoices + (id to edge) }, { qualityOpen = false })
    com.aumakua.app.ui.theme.GlassPage(
        title = username?.let { "@$it" } ?: stringResource(R.string.saved_collections), onBack = onBack,
        onSearch = onPreview, searchQuery = username?.let { "@$it" }.orEmpty(),
        actions = {
            IconButton(onClick = { qualityOpen = true }, enabled = !busy && posts.any { post -> post.items.any { it.isVideo } }) {
                Icon(Icons.Default.Settings, stringResource(R.string.video_quality))
            }
        },
    ) { padding ->
        LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.fillMaxSize().testTag("profile-post-grid"),
            contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (loggedIn) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(container.session.username().orEmpty(), Modifier.weight(1f), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    FilterChip(selected = container.publicAccountMode(), onClick = { accountChoice = true }, enabled = !busy,
                        label = { Text(stringResource(if (container.publicAccountMode()) R.string.access_account else R.string.access_guest)) },
                        modifier = Modifier.testTag("profile-access-mode"))
                    TextButton(onClick = { confirmLogout = true }) { Text(stringResource(R.string.login_logout)) }
                }

                }
}
            profile?.let { p -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(end = 52.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            AsyncImage(p.avatarUrl, stringResource(R.string.profile_avatar_preview),
                                Modifier.size(88.dp).testTag("profile-avatar").then(Modifier.clickable(enabled = p.avatarUrl != null) { avatarOpen = true })
                                    .then(Modifier.clip(androidx.compose.foundation.shape.CircleShape)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text(p.fullName ?: p.username, style = MaterialTheme.typography.headlineSmall)
                                Text("@${p.username}", style = MaterialTheme.typography.titleMedium)
                                if (p.privacyKnown) Text(if (p.isPrivate) "private" else "public",
                                    modifier = Modifier.testTag("profile-privacy"), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                            val favorite = favorites.any { it.username.equals(p.username, true) }
                            Box(modifier = Modifier.align(Alignment.TopEnd).size(48.dp).combinedClickable(
                                onLongClick = { categoriesOpen = true }, onClick = {
                                container.favorites.toggle(com.aumakua.app.data.FavoritesRepository.Profile(
                                    p.username, p.fullName ?: p.username, p.avatarUrl, followers = p.followerCount))
                            }).testTag("profile-favorite"), contentAlignment = Alignment.Center) {
                                Icon(if (favorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                                    stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            listOf(p.mediaCount to R.string.profile_posts, p.followerCount to R.string.profile_followers,
                                p.followingCount to R.string.profile_following).forEach { (value, label) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(value?.let { java.text.NumberFormat.getIntegerInstance().format(it) } ?: "—",
                                        style = MaterialTheme.typography.titleLarge)
                                    Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        com.aumakua.app.ui.components.ProfileBiography(p.biography, onPreview)
                        if (p.externalUrl.isNotBlank()) Text(p.externalUrl, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!p.isPrivate) Button(onClick = { onMonitor(p.username) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.watch_start), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            com.aumakua.app.ui.components.ThumbnailDownloadButton(container,
                                p.takeIf { it.avatarUrl != null }?.let { com.aumakua.app.engine.ProfileMedia.avatar(it) },
                                modifier = Modifier.weight(1f), label = stringResource(R.string.profile_avatar_download_action),
                                prepare = { api.avatarMedia(p) })
                        }
                    }
                }

                }
} }
            if (username != null) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("posts" to R.string.watch_posts, "reels" to R.string.profile_reels, "stories" to R.string.watch_stories,
                        "highlights" to R.string.watch_highlights).forEach { (key, label) ->
                        FilterChip(modifier = Modifier.weight(1f).testTag("profile-category-$key"), selected = tab == key, onClick = { fetch(key) }, enabled = !busy,
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(stringResource(label), maxLines = 1, style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
                            } })
                    }
                }

                }
}
            if (username != null && profile?.privacyKnown == true && (profile?.isPrivate == false || loggedIn)) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Button(onClick = {
                    scope.launch {
                        busy = true
                        try { DownloadLauncher.launchProfileArchive(container, username, groupZip); onDownloads() }
                        catch (e: Exception) { error = AppError.fromThrowable(e) }
                        finally { busy = false }
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.profile_download_entire))
                }

                }
}
            if (busy) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                if (fetchJob?.isActive == true) TextButton(onClick = {
                    fetchGeneration++; fetchJob?.cancel(); busy = false
                }) { Text(stringResource(R.string.downloads_cancel)) }

                }
}
            error?.let { e -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Text(errorMessage(e), color = MaterialTheme.colorScheme.error)
                if (e is AppError.LoginRequired) TextButton(onClick = onLogin) { Text(stringResource(R.string.login_button)) }
                com.aumakua.app.ui.components.ReloadButton(busy, { fetch(tab, if (retryAppend) retryCursor else collectionId, append = retryAppend) })

                }
} }
            if (!loggedIn && profile?.isPrivate == true) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Text(stringResource(R.string.browser_login_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onLogin) { Text(stringResource(R.string.browser_login)) }

                }
}
            if (username == null && tab == "collections") {
                itemsIndexed(collections, key = { _, c -> c.id }) { _, collection ->
                    Card(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        collectionId = collection.id; collectionName = collection.name
                        fetch("collection", collection.id)
                    }) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                                if (collection.cover != null) AsyncImage(collection.cover, null, Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                else Icon(if (collection.id == "all") Icons.Default.Bookmarks else Icons.Default.Folder,
                                    null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Text(if (collection.id == "all") stringResource(R.string.saved_all) else collection.name,
                                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                            if (collection.id != "all") Text(collection.count.toString(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (username == null && tab == "collection") item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Text(collectionName, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { fetch("collections") }, enabled = !busy) { Text(stringResource(R.string.saved_collections)) }

                }
}
            itemsIndexed(highlights, key = { _, h -> h.id }) { _, highlight ->
                Card(Modifier.testTag("profile-highlight-tile").fillMaxWidth().clickable(enabled = !busy) {
                    collectionId = highlight.id; fetch("highlight", highlight.id)
                }, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AsyncImage(highlight.coverUrl, highlight.title, Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(androidx.compose.foundation.shape.CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                        Text(highlight.title, Modifier.fillMaxWidth().heightIn(min = 36.dp), maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (posts.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.browser_count, posts.size), style = MaterialTheme.typography.titleMedium)
                com.aumakua.app.ui.components.MediaDownloadActions(
                    onZip = { download(posts.filterIndexed { i, _ -> selected.isEmpty() || i in selected }, true) },
                    onFiles = { download(posts.filterIndexed { i, _ -> selected.isEmpty() || i in selected }, false) },
                    onSelectAll = { selected = posts.indices.toSet() }, onClear = { selected = emptySet() },
                    hasSelection = selected.isNotEmpty(), selectedCount = com.aumakua.app.engine.DownloadUnits.selectedItemCount(posts, selected), enabled = posts.isNotEmpty() && !busy,
                    zipMode = groupZip, onModeChange = { groupZip = it })

                }

                }
}
            itemsIndexed(posts, key = { index, post -> "${post.mediaId}:$index" }) { index, post ->
                com.aumakua.app.ui.components.PostGridTile(post, index in selected,
                    imageLoader = gridImageLoader,
                    resolveCover = if (profile?.privacyKnown == true && profile?.isPrivate == false)
                        ({ post -> container.profileCovers.resolve(post) }) else null,
                    onOpen = { onPreview(post.permalink) },
                    onToggle = { selected = if (index in selected) selected - index else selected + index })
            }
            if (tab in setOf("posts", "reels") && nextPostsCursor != null) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                OutlinedButton(onClick = { fetch(tab, nextPostsCursor, append = true) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.browser_load_more)) }

                }
}
            if (tab != "profile" && profile?.isPrivate != true && !busy && error == null && posts.isEmpty() && highlights.isEmpty() && tab != "collections") item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {

                Text(stringResource(R.string.browser_empty))

                }
}
        }
    }
}
