package com.aumakua.app.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
@OptIn(ExperimentalMaterial3Api::class)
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
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<AppError?>(null) }
    var tab by remember { mutableStateOf("posts") }
    var collectionId by remember { mutableStateOf<String?>(null) }
    var collectionName by remember { mutableStateOf("") }
    val loggedIn = container.session.isLoggedIn()

    fun fetch(kind: String, id: String? = null) {
        if (busy || (profile?.isPrivate == true && kind in setOf("stories", "highlights", "highlight"))) return
        tab = kind
        selected = emptySet()
        posts = emptyList()
        highlights = emptyList()
        error = null
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        "posts" -> {
                            val p = container.sessionApi.profileByUsername(username!!)
                            withContext(Dispatchers.Main) { profile = p }
                            if (!p.isPrivate) {
                                val media = container.sessionApi.allPosts(p)
                                withContext(Dispatchers.Main) { posts = media }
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
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = AppError.fromThrowable(e) }
            finally { busy = false }
        }
    }

    fun download(media: List<PostInfo>, zip: Boolean) {
        if (media.isEmpty() || busy) return
        busy = true
        scope.launch {
            try {
                DownloadLauncher.launch(container, DownloadLauncher.Request(
                    posts = media,
                    title = collectionName.ifBlank { username ?: "Saved" },
                    source = username?.let { "https://www.instagram.com/$it/" } ?: "https://www.instagram.com/",
                    kind = if (zip) "ZIP" else "GROUP",
                    mode = if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES,
                    quality = container.settings.defaultQuality, notify = true,
                ))
                onDownloads()
            } catch (e: Exception) { error = AppError.fromThrowable(e) }
            finally { busy = false }
        }
    }

    LaunchedEffect(username, loggedIn) { fetch(if (username == null) "collections" else "posts") }
    Scaffold(topBar = {
        TopAppBar(title = { Text(username?.let { "@$it" } ?: stringResource(R.string.saved_collections)) },
            navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.browser_back)) } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            profile?.let { p -> item {
                Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AsyncImage(p.avatarUrl, null, Modifier.size(84.dp))
                        Text(p.fullName ?: p.username, style = MaterialTheme.typography.headlineMedium)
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
                        if (p.isPrivate) Text(stringResource(R.string.profile_private), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = {
                            val avatar = p.avatarUrl ?: return@OutlinedButton
                            download(listOf(PostInfo(mediaId = "avatar:${p.id}", shortcode = null,
                                permalink = "https://www.instagram.com/${p.username}/", type = com.aumakua.app.engine.PostType.POST,
                                caption = null, takenAt = null, receivedAt = System.currentTimeMillis(),
                                ownerUsername = p.username, ownerUrl = "https://www.instagram.com/${p.username}/",
                                likeCount = null, commentCount = null, viewCount = null, location = null,
                                taggedUsers = emptyList(), hashtags = emptyList(), thumbUrl = avatar,
                                items = listOf(com.aumakua.app.engine.MediaItem(1, false, avatar, emptyList(), "avatar:${p.id}")))), false)
                        }, enabled = !busy && p.avatarUrl != null) { Text(stringResource(R.string.profile_download_avatar)) }
                        Text(p.biography)
                        if (p.externalUrl.isNotBlank()) Text(p.externalUrl, color = MaterialTheme.colorScheme.primary)
                        Button(onClick = { onMonitor(p.username) }) { Text(stringResource(R.string.watch_start)) }
                    }
                }
            } }
            if (username != null && profile?.isPrivate == false) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("posts" to R.string.watch_posts, "stories" to R.string.watch_stories,
                        "highlights" to R.string.watch_highlights).forEach { (key, label) ->
                        FilterChip(selected = tab == key, onClick = { fetch(key) }, enabled = !busy,
                            label = { Text(stringResource(label)) })
                    }
                }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { e -> item {
                Text(errorMessage(e), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { fetch(tab, collectionId) }) { Text(stringResource(R.string.browser_retry)) }
            } }
            if (!loggedIn && profile?.isPrivate != true) item {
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
                    Button(onClick = { download(posts.filterIndexed { i, _ -> i in selected }, true) },
                        enabled = selected.isNotEmpty() && !busy) { Text(stringResource(R.string.browser_zip)) }
                    OutlinedButton(onClick = { download(posts.filterIndexed { i, _ -> i in selected }, false) },
                        enabled = selected.isNotEmpty() && !busy) { Text(stringResource(R.string.browser_files)) }
                }
            }
            itemsIndexed(posts, key = { index, post -> "${post.mediaId}:$index" }) { index, post ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(index in selected, { checked -> selected = if (checked) selected + index else selected - index })
                        AsyncImage(post.thumbUrl ?: post.items.firstOrNull()?.imageUrl, null, Modifier.size(76.dp))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("${index + 1} · ${post.ownerUsername}", style = MaterialTheme.typography.titleSmall)
                            Text(post.caption.orEmpty(), maxLines = 3)
                            if (post.shortcode != null) TextButton(onClick = { onPreview(post.permalink) }) {
                                Text(stringResource(R.string.home_preview))
                            }
                        }
                    }
                }
            }
            if (profile?.isPrivate != true && !busy && error == null && posts.isEmpty() && highlights.isEmpty() && tab != "collections") item {
                Text(stringResource(R.string.browser_empty))
            }
        }
    }
}
