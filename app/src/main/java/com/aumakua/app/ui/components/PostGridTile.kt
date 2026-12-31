package com.aumakua.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.aumakua.app.engine.PostInfo

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PostGridTile(post: PostInfo, selected: Boolean, onOpen: () -> Unit, onToggle: () -> Unit, imageLoader: coil.ImageLoader? = null,
    resolveCover: (suspend (PostInfo) -> PostInfo?)? = null) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(4.dp)).testTag("profile-post-tile")
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .combinedClickable(onClick = onOpen, onLongClick = onToggle)) {
        var refreshed by remember(post.shortcode) { mutableStateOf<PostInfo?>(null) }
        val displayed = refreshed ?: post
        val urls = remember(displayed.thumbUrl, displayed.previewUrls, displayed.items) {
            (listOfNotNull(displayed.thumbUrl?.takeIf { it.isNotBlank() }) + displayed.previewUrls + displayed.items.mapNotNull { it.imageUrl }).distinct()
        }
        var retry by remember(urls) { mutableIntStateOf(0) }
        var attempt by remember(urls) { mutableIntStateOf(0) }
        var loading by remember(urls) { mutableStateOf(true) }
        var failed by remember(urls) { mutableStateOf(urls.isEmpty()) }
        var resolving by remember(post.shortcode) { mutableStateOf(false) }
        var resolvedAttempt by remember(post.shortcode, retry) { mutableStateOf(false) }
        LaunchedEffect(failed, retry, post.shortcode) {
            if (failed && !resolvedAttempt && resolveCover != null) {
                resolvedAttempt = true
                resolving = true
                try { refreshed = resolveCover(post) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { /* Keep the original retry affordance; never invent a cover. */ }
                finally { resolving = false }
            }
        }
        AsyncImage(model = coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
            .data(urls.getOrNull(attempt)).setParameter("manual-preview-retry", retry)
            .addHeader("User-Agent", com.aumakua.app.engine.Http.WEB_USER_AGENT)
            .addHeader("Referer", com.aumakua.app.engine.AnonymousStories.referer(urls.getOrNull(attempt))).build(),
            contentDescription = post.caption?.take(80) ?: post.ownerUsername,
            imageLoader = imageLoader ?: androidx.compose.ui.platform.LocalContext.current.imageLoader,
            modifier = Modifier.fillMaxSize().testTag("profile-post-image").semantics {
                stateDescription = if (failed) "unavailable" else if (loading) "loading" else "loaded"
            }, contentScale = ContentScale.Crop,
            onLoading = { loading = true; failed = false },
            onSuccess = { loading = false; failed = false },
            onError = {
                if (attempt < urls.lastIndex) { loading = true; attempt++ }
                else { loading = false; failed = true }
            })
        if (resolving || loading && urls.isNotEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center).size(22.dp), strokeWidth = 2.dp)
        if (failed) IconButton(onClick = { attempt = 0; retry++; failed = false; loading = urls.isNotEmpty() },
            modifier = Modifier.align(Alignment.BottomEnd).size(32.dp).testTag("profile-post-preview-retry")) {
            Text("↻", style = MaterialTheme.typography.headlineMedium)
        }
        Checkbox(selected, { onToggle() }, Modifier.align(Alignment.TopStart).size(36.dp).testTag("profile-post-select"))
        val icon = when {
            post.items.size > 1 -> Icons.Default.Collections
            post.items.any { it.isVideo } || post.type == com.aumakua.app.engine.PostType.REEL -> Icons.Default.PlayArrow
            else -> null
        }
        if (icon != null) Surface(Modifier.align(Alignment.TopEnd).padding(5.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .75f)) {
            Icon(icon, null, Modifier.size(22.dp))
        }
    }
}
