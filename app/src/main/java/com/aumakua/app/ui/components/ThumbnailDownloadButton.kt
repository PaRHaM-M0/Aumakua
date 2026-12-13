package com.aumakua.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.launch

@Composable
fun ThumbnailDownloadButton(container: AppContainer, thumbnail: PostInfo?,
    enqueue: suspend (PostInfo) -> Unit = { post ->
        DownloadLauncher.launch(container, DownloadLauncher.Request(listOf(post),
            "Thumbnail", post.permalink, "THUMBNAIL", DownloadWorker.MODE_FILES,
            container.settings.defaultQuality, true))
        Unit
    }) {
    if (thumbnail == null) return
    val scope = rememberCoroutineScope()
    var busy by remember(thumbnail.mediaId, thumbnail.thumbUrl) { mutableStateOf(false) }
    var status by remember(thumbnail.mediaId, thumbnail.thumbUrl) { mutableStateOf<String?>(null) }
    val queued = stringResource(R.string.preview_started)
    TextButton(modifier = Modifier.testTag("download-thumbnail"), enabled = !busy, onClick = {
        busy = true
        scope.launch {
            try {
                enqueue(thumbnail)
                status = queued
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { status = container.appContext.getString(R.string.err_unknown) }
            finally { busy = false }
        }
    }) { Text(stringResource(R.string.download_thumbnail)) }
    status?.let { Text(it) }
}
