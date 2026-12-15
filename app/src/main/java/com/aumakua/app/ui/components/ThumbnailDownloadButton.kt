package com.aumakua.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aumakua.app.R
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.work.DownloadLauncher
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.launch

@Composable
fun ThumbnailDownloadButton(container: AppContainer, thumbnail: PostInfo?,
    modifier: Modifier = Modifier, label: String? = null,
    prepare: suspend (PostInfo) -> PostInfo = { it }, enqueue: (suspend (PostInfo) -> Unit)? = null) {
    if (thumbnail == null) return
    val scope = rememberCoroutineScope()
    var queueing by remember(thumbnail.mediaId, thumbnail.thumbUrl) { mutableStateOf(false) }
    var taskId by remember(thumbnail.mediaId, thumbnail.thumbUrl) { mutableStateOf<Long?>(null) }
    var failed by remember(thumbnail.mediaId, thumbnail.thumbUrl) { mutableStateOf(false) }
    val tasks by remember(container) { container.db.downloadDao().observe("") }.collectAsStateWithLifecycle(emptyList())
    val task = tasks.firstOrNull { it.id == taskId }
    val active = queueing || taskId != null && (task == null || task.state in setOf("QUEUED", "RUNNING"))
    val fraction = if (task?.state == "DONE") 1f else (task?.progress ?: 0) / 100f
    val borderAlpha by downloadBorderAlpha(active, task?.state == "DONE", taskId)
    val indeterminate = active && fraction <= 0
    val phase = if (indeterminate) {
        val transition = rememberInfiniteTransition(label = "thumbnail-border")
        val value by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "thumbnail-phase")
        value
    } else 0f
    val color = MaterialTheme.colorScheme.primary
    OutlinedButton(shape = CircleShape, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = modifier.testTag("download-thumbnail")
        .semantics {
            if (active) progressBarRangeInfo = if (indeterminate) ProgressBarRangeInfo.Indeterminate
                else ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
        }.drawWithContent {
            drawContent()
            if (borderAlpha > 0f) {
                // Material buttons reserve vertical touch-target space outside the visible capsule.
                val verticalInset = ((size.height - 40.dp.toPx()) / 2f).coerceAtLeast(0f)
                val inset = .5.dp.toPx()
                val path = Path().apply { addRoundRect(RoundRect(Rect(inset, verticalInset + inset, size.width - inset, size.height - verticalInset - inset),
                    CornerRadius((size.height - 2 * verticalInset) / 2))) }
                val measure = PathMeasure().apply { setPath(path, true) }
                val segment = Path()
                val start = if (indeterminate) phase * measure.length else 0f
                val end = if (indeterminate) start + measure.length * .24f else measure.length * fraction.coerceIn(0f, 1f)
                measure.getSegment(start, minOf(end, measure.length), segment, true)
                if (end > measure.length) measure.getSegment(0f, end - measure.length, segment, true)
                drawPath(segment, color.copy(alpha = borderAlpha), style = Stroke(1.dp.toPx()))
            }
        }, enabled = !active, onClick = {
        queueing = true; failed = false
        scope.launch {
            try {
                if (enqueue != null) enqueue(thumbnail)
                else if (task != null && task.state in setOf("FAILED", "CANCELED")) {
                    failed = !DownloadLauncher.retry(container, task.id)
                } else if (task?.state == "PAUSED") {
                    DownloadLauncher.resume(container, task.id)
                } else {
                    val media = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { prepare(thumbnail) }
                    taskId = DownloadLauncher.launch(container, DownloadLauncher.Request(listOf(media),
                        label ?: "Thumbnail", thumbnail.permalink, "THUMBNAIL", DownloadWorker.MODE_FILES,
                        container.settings.defaultQuality, true))
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { queueing = false }
        }
    }) { Text(stringResource(if (failed || task?.state == "FAILED") R.string.retry else R.string.download_thumbnail).let { if (!failed && task?.state != "FAILED") label ?: it else it },
        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelSmall) }
}

/** Completion feedback has a bounded lifetime; active transfers are never timed out visually. */
@Composable
internal fun downloadBorderAlpha(active: Boolean, completed: Boolean, token: Any?): State<Float> {
    var completedBorder by remember(token) { mutableStateOf(false) }
    LaunchedEffect(token, completed) {
        completedBorder = completed
        if (completed) { kotlinx.coroutines.delay(5_000); completedBorder = false }
    }
    return animateFloatAsState(if (active || completedBorder) 1f else 0f, tween(350), label = "thumbnail-completion-fade")
}
