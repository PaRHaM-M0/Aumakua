package com.aumakua.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.SessionApi
import com.aumakua.app.engine.ThumbnailMedia
import com.aumakua.app.ui.preview.DetailsContent

/** Uses already resolved story data: opening details does not refetch or mark it seen. */
@Composable
fun StoryPreviewDialog(container: AppContainer, username: String, story: SessionApi.StoryItem,
    onDismiss: () -> Unit, onProfile: (String) -> Unit, onDownload: () -> Unit) {
    val context = LocalContext.current
    val post = remember(username, story) { container.sessionApi.storyAsPost(username, story) }
    var play by remember(story.mediaId) { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 600.dp).fillMaxWidth(.94f).fillMaxHeight(.9f),
            shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) {
                        if (play && story.videoUrl != null) AndroidView(
                            factory = { ctx -> VideoView(ctx).apply {
                                setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                                setVideoURI(Uri.parse(story.videoUrl))
                                setOnPreparedListener { start() }
                            } }, modifier = Modifier.fillMaxSize(), onReset = null,
                            onRelease = { it.stopPlayback() })
                        else {
                            AsyncImage(story.imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            if (story.isVideo && story.videoUrl != null) FilledIconButton({ play = true }) {
                                Icon(Icons.Default.PlayArrow, stringResource(R.string.preview_type_video))
                            }
                        }
                    }
                    DetailsContent(post, container.settings, context.resources.configuration.locales[0],
                        onCopyCaption = { caption -> (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("caption", caption)) },
                        onOpenUrl = { ExternalLinks.open(context, it) },
                        onOpenProfile = { onDismiss(); onProfile(it) }, showHeading = false, showEngagement = false,
                        extraActions = { modifier -> ThumbnailDownloadButton(container, ThumbnailMedia.from(post), modifier) })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ onDismiss(); onProfile(username) }, Modifier.weight(1f)) {
                        Text("@$username", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Button(onDownload) { Text(stringResource(R.string.preview_download_selected) + " (1)") }
                    IconButton(onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                }
            }
        }
    }
}
