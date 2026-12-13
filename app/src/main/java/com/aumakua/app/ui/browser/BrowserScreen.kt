package com.aumakua.app.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import com.aumakua.app.ui.preview.VideoQualityDialog
import com.aumakua.app.ui.preview.QualityEntry
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.ui.components.errorMessage
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Profile and saved-collection browser. Public profile/posts are attempted without login;
 * protected endpoints are only requested after the user chooses that content type. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(
    container: AppContainer,
    username: String?,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onPreview: (String) -> Unit,
    onMonitor: (String) -> Unit,
    onDownloads: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profile by remember(username) { mutableStateOf<SessionApi.Profile?>(null) }
    var posts by remember(username) { mutableStateOf(emptyList<PostInfo>()) }
    var highlights by remember(username) { mutableStateOf(emptyList<SessionApi.Highlight>()) }
    var collections by remember { mutableStateOf(emptyList<SessionApi.SavedCollection>()) }
    var selected by remember(username) { mutableStateOf(emptySet<Int>()) }
    var busy by remember(username) { mutableStateOf(false) }
    var fetchGeneration by remember(username) { mutableIntStateOf(0) }
    var retryAppend by remember(username) { mutableStateOf(false) }
    var retryCursor by remember(username) { mutableStateOf<String?>(null) }
    var nextPostsCursor by remember(username) { mutableStateOf<String?>(null) }
    val visitedPostCursors = remember(username) { mutableSetOf<String>() }
    var fetchJob by remember(username) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var tab by remember { mutableStateOf("posts") }
    var collectionId by remember { mutableStateOf<String?>(null) }
    var collectionName by remember { mutableStateOf("") }
    var avatarOpen by remember(username) { mutableStateOf(false) }
    var qualityOpen by remember(username) { mutableStateOf(false) }
    var qualityChoices by remember(username) { mutableStateOf(emptyMap<String, Int>()) }
    fun key(post: PostInfo, index: Int) = "${post.mediaId ?: post.permalink}:$index"
    var loggedIn by remember { mutableStateOf(container.session.isLoggedIn()) }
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
                kotlinx.coroutines.withTimeout(45_000) {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        "posts", "profile" -> {
                            val p = if (kind == "posts") profile ?: container.sessionApi.profileByUsername(username!!)
                                else container.sessionApi.profileByUsername(username!!)
                            withContext(Dispatchers.Main) { profile = p }
                            if (kind == "profile" && p.privacyKnown) {
                                // Enrichment must not discard an already usable header on refusal.
                                try {
                                    val enriched = container.sessionApi.enrichProfile(p)
                                    withContext(Dispatchers.Main) { profile = enriched }
                                } catch (e: AppError) { withContext(Dispatchers.Main) { error = e } }
                            }
                            if (kind == "posts" && !p.privacyKnown) throw AppError.PublicAccessBlocked("privacy-not-confirmed")
                            if (kind == "posts") {
                                val cursor = if (append) id else null
                                val gathered = mutableListOf<PostInfo>()
                                val cursors = mutableSetOf<String>()
                                var next = cursor
                                do {
                                    val chunk = container.sessionApi.profilePostsPage(p, next)
                                    gathered += chunk.posts
                                    withContext(Dispatchers.Main) {
                                        posts = (if (append) posts + chunk.posts else gathered.toList())
                                            .distinctBy { it.mediaId ?: it.permalink }
                                        nextPostsCursor = chunk.nextCursor
                                    }
                                    next = chunk.nextCursor
                                    if (next != null && (!cursors.add(next) || chunk.posts.isEmpty()))
                                        throw AppError.PublicAccessBlocked("profile-browser-pagination-stalled")
                                } while (next != null && gathered.size < 100)
                                val page = SessionApi.ProfilePostsPage(gathered, next)
                                withContext(Dispatchers.Main) {
                                    if (page.nextCursor != null && !visitedPostCursors.add(page.nextCursor))
                                        throw AppError.PublicAccessBlocked("profile-browser-cursor-repeated")
                                    posts = (if (append) posts + page.posts else page.posts).distinctBy { it.mediaId ?: it.permalink }
                                    nextPostsCursor = page.nextCursor
                                }
                            }
                        }
                        "stories" -> {
                            val media = container.sessionApi.activeStories(username!!).map {
                                container.sessionApi.storyAsPost(username, it)
                            }
                            withContext(Dispatchers.Main) { posts = media }
                        }
                        "highlights" -> {
                            val result = container.sessionApi.highlights(username!!)
                            withContext(Dispatchers.Main) { highlights = result }
                        }
                        "highlight" -> {
                            val media = container.sessionApi.highlightMedia(id!!)
                            withContext(Dispatchers.Main) { posts = media }
                        }
                        "collections" -> {
                            val result = container.sessionApi.savedCollections()
                            withContext(Dispatchers.Main) { collections = result }
                        }
                        "collection" -> {
                            val media = container.sessionApi.collectionPosts(id!!)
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
                            container.sessionApi.avatarMedia(profile!!) else container.sessionApi.resolveBrowserPost(post) }.map { post -> post.copy(items = post.items.map { item ->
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

    DisposableEffect(username) { onDispose { fetchJob?.cancel() } }

    if (avatarOpen) AlertDialog(onDismissRequest = { avatarOpen = false },
        title = { Text(stringResource(R.string.profile_avatar_preview)) },
        text = { AsyncImage(profile?.avatarUrl, null, Modifier.fillMaxWidth().aspectRatio(1f),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit) },
        confirmButton = { TextButton(onClick = {
            profile?.let { download(listOf(com.aumakua.app.engine.ProfileMedia.avatar(it)), false) }
        }, enabled = !busy && profile?.avatarUrl != null) { Text(stringResource(R.string.profile_avatar_download_action)) } },
        dismissButton = { TextButton(onClick = { avatarOpen = false }) { Text(stringResource(R.string.quality_done)) } })

    com.aumakua.app.ui.components.PageReloadEffect(busy) {
        if (!busy) {
            scope.launch {
                withContext(Dispatchers.IO) { container.sessionApi.invalidateProfile(username) }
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
            container.logout(); loggedIn = false; profile = null; posts = emptyList(); highlights = emptyList(); collections = emptyList()
            confirmLogout = false
        }) { Text(stringResource(R.string.login_logout)) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.no)) } })

    LaunchedEffect(username, loggedIn) { fetch(if (username == null) "collections" else "profile") }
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
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loggedIn) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(container.session.username().orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { confirmLogout = true }) { Text(stringResource(R.string.login_logout)) }
                }
            }
            profile?.let { p -> item {
                Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            AsyncImage(p.avatarUrl, stringResource(R.string.profile_avatar_preview),
                                Modifier.size(88.dp).then(Modifier.clickable(enabled = p.avatarUrl != null) { avatarOpen = true })
                                    .then(Modifier.clip(androidx.compose.foundation.shape.CircleShape)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text(p.fullName ?: p.username, style = MaterialTheme.typography.headlineSmall)
                                Text("@${p.username}", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        Text(stringResource(if (!p.privacyKnown) R.string.profile_public_metadata_only
                            else if (p.isPrivate) R.string.profile_private_route else R.string.profile_guest_route),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        if (!p.isPrivate) Text(
                            if (container.publicAccountMode()) stringResource(R.string.account_access_active, container.session.username().orEmpty())
                            else stringResource(R.string.account_access_guest), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        if (p.isPrivate) Text(stringResource(if (p.privacyKnown) R.string.profile_private else R.string.profile_public_metadata_only), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = {
                            download(listOf(com.aumakua.app.engine.ProfileMedia.avatar(p)), false)
                        }, enabled = !busy && p.avatarUrl != null) { Text(stringResource(R.string.profile_download_avatar)) }
                        Text(p.biography)
                        if (p.externalUrl.isNotBlank()) Text(p.externalUrl, color = MaterialTheme.colorScheme.primary)
                        if (!p.isPrivate) Button(onClick = { onMonitor(p.username) }) { Text(stringResource(R.string.watch_start)) }
                    }
                }
            } }
            if (username != null && profile?.privacyKnown == true && (profile?.isPrivate == false || loggedIn)) item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("posts" to R.string.watch_posts, "stories" to R.string.watch_stories,
                        "highlights" to R.string.watch_highlights).forEach { (key, label) ->
                        FilterChip(selected = tab == key, onClick = { fetch(key) }, enabled = !busy,
                            label = { Text(stringResource(label)) })
                    }
                }
            }
            if (username != null && profile?.privacyKnown == true && (profile?.isPrivate == false || loggedIn)) item {
                Button(onClick = {
                    scope.launch {
                        busy = true
                        try { DownloadLauncher.launchProfileArchive(container, username); onDownloads() }
                        catch (e: Exception) { error = AppError.fromThrowable(e) }
                        finally { busy = false }
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.profile_download_entire))
                }
            }
            if (busy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (fetchJob?.isActive == true) TextButton(onClick = {
                    fetchGeneration++; fetchJob?.cancel(); busy = false
                }) { Text(stringResource(R.string.downloads_cancel)) }
            }
            error?.let { e -> item {
                Text(errorMessage(e), color = MaterialTheme.colorScheme.error)
                if (e is AppError.LoginRequired) TextButton(onClick = onLogin) { Text(stringResource(R.string.login_button)) }
                com.aumakua.app.ui.components.ReloadButton(busy, { fetch(tab, if (retryAppend) retryCursor else collectionId, append = retryAppend) })
            } }
            if (!loggedIn && profile?.isPrivate == true) item {
                Text(stringResource(R.string.browser_login_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onLogin) { Text(stringResource(R.string.browser_login)) }
            }
            if (username == null && tab == "collections") {
                itemsIndexed(collections, key = { _, c -> c.id }) { _, collection ->
                    Card(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        collectionId = collection.id; collectionName = collection.name
                        fetch("collection", collection.id)
                    }) {
                        Text(if (collection.id == "all") stringResource(R.string.saved_all) else collection.name, Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (username == null && tab == "collection") item {
                Text(collectionName, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { fetch("collections") }, enabled = !busy) { Text(stringResource(R.string.saved_collections)) }
            }
            itemsIndexed(highlights, key = { _, h -> h.id }) { _, highlight ->
                Card(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                    collectionId = highlight.id; fetch("highlight", highlight.id)
                }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(highlight.coverUrl, null, Modifier.size(56.dp))
                        Text(highlight.title, Modifier.padding(12.dp))
                    }
                }
            }
            if (posts.isNotEmpty()) item {
                Text(stringResource(R.string.browser_count, posts.size), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { selected = if (selected.size == posts.size) emptySet() else posts.indices.toSet() }) {
                    Text(stringResource(R.string.browser_select_all))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { download(posts.filterIndexed { i, _ -> selected.isEmpty() || i in selected }, true) },
                        enabled = posts.isNotEmpty() && !busy) { Text(stringResource(R.string.browser_zip)) }
                    OutlinedButton(onClick = { download(posts.filterIndexed { i, _ -> selected.isEmpty() || i in selected }, false) },
                        enabled = posts.isNotEmpty() && !busy) { Text(stringResource(R.string.browser_files)) }
                }
            }
            itemsIndexed(posts, key = { index, post -> "${post.mediaId}:$index" }) { index, post ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(index in selected, { checked -> selected = if (checked) selected + index else selected - index })
                        AsyncImage(post.thumbUrl ?: post.items.firstOrNull()?.imageUrl, null, Modifier.size(76.dp))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("${index + 1} · ${post.ownerUsername}", style = MaterialTheme.typography.titleSmall)
                            if (!post.caption.isNullOrBlank()) {
                                var captionOpen by remember(post.mediaId, posts.size) { mutableStateOf(posts.size == 1) }
                                TextButton(onClick = { captionOpen = !captionOpen }) {
                                    Text(stringResource(R.string.preview_caption_toggle) + if (captionOpen) " ▲" else " ▼")
                                }
                                if (captionOpen) Text(post.caption)
                            }
                            if (post.shortcode != null) TextButton(onClick = { onPreview(post.permalink) }) {
                                Text(stringResource(R.string.home_preview))
                            }
                        }
                    }
                }
            }
            if (tab == "posts" && nextPostsCursor != null) item {
                OutlinedButton(onClick = { fetch("posts", nextPostsCursor, append = true) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.browser_load_more)) }
            }
            if (tab != "profile" && profile?.isPrivate != true && !busy && error == null && posts.isEmpty() && highlights.isEmpty() && tab != "collections") item {
                Text(stringResource(R.string.browser_empty))
            }
        }
    }
}
