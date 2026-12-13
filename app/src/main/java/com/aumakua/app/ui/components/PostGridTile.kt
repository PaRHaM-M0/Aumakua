package com.aumakua.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aumakua.app.engine.PostInfo

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PostGridTile(post: PostInfo, selected: Boolean, onOpen: () -> Unit, onToggle: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).testTag("profile-post-tile")
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .combinedClickable(onClick = onOpen, onLongClick = onToggle)) {
        AsyncImage(coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current)
            .data(post.thumbUrl ?: post.items.firstOrNull { it.imageUrl != null }?.imageUrl)
            .addHeader("User-Agent", com.aumakua.app.engine.Http.WEB_USER_AGENT)
            .addHeader("Referer", "https://www.instagram.com/").build(),
            post.caption?.take(80) ?: post.ownerUsername, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
