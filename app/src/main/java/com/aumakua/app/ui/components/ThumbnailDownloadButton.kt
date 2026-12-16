package com.aumakua.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    val color = MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha)
    val outline = MaterialTheme.colorScheme.outline
    // The progress IS the Material border, not an independently estimated overlay.
    // Material owns the shape, insets and touch-target geometry at every font size.
    val progress = if (indeterminate) .24f else fraction.coerceIn(0f, 1f)
    val start = if (indeterminate) phase else 0f
    val brush = androidx.compose.ui.graphics.Brush.sweepGradient(
        *(if (active) capsuleMeteorStops(start, progress, outline, color)
            else capsuleProgressStops(start, progress, outline, color)).toTypedArray())
    OutlinedButton(shape = CircleShape, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        border = androidx.compose.foundation.BorderStroke(if (borderAlpha > .01f) 2.dp else 1.dp, brush),
        modifier = modifier.heightIn(min = 32.dp).testTag("download-thumbnail")
        .semantics {
            if (active) progressBarRangeInfo = if (indeterminate) ProgressBarRangeInfo.Indeterminate
                else ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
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
    return animateFloatAsState(if (active || completedBorder) 1f else 0f, tween(if (active || completedBorder) 180 else 1500), label = "thumbnail-completion-fade")
}

/** Hard gradient boundaries preserve the normal outline outside the progress arc. */
internal fun capsuleProgressStops(start: Float, fraction: Float,
    base: androidx.compose.ui.graphics.Color, progress: androidx.compose.ui.graphics.Color
): List<Pair<Float, androidx.compose.ui.graphics.Color>> {
    val length = fraction.coerceIn(0f, 1f)
    if (length <= 0f || progress.alpha <= 0f) return listOf(0f to base, 1f to base)
    val ink = androidx.compose.ui.graphics.lerp(base, progress.copy(alpha = 1f), progress.alpha)
    if (length >= 1f) return listOf(0f to ink, 1f to ink)
    val from = ((start % 1f) + 1f) % 1f
    val end = from + length
    return if (end <= 1f) listOf(0f to base, from to base, from to ink, end to ink, end to base, 1f to base)
    else listOf(0f to ink, end - 1f to ink, end - 1f to base, from to base, from to ink, 1f to ink)
}

/** A luminous head stays inside Material's own border shader, so there is no
 * second estimated capsule whose shape or touch-target insets can drift. */
internal fun capsuleMeteorStops(start: Float, fraction: Float,
    base: androidx.compose.ui.graphics.Color, progress: androidx.compose.ui.graphics.Color
): List<Pair<Float, androidx.compose.ui.graphics.Color>> {
    val length = fraction.coerceIn(0f, 1f)
    if (length <= 0f || length >= 1f || progress.alpha <= 0f)
        return capsuleProgressStops(start, fraction, base, progress)
    val from = ((start % 1f) + 1f) % 1f
    val end = (from + length) % 1f
    val tail = minOf(.045f, length / 2f)
    val ink = androidx.compose.ui.graphics.lerp(base, progress.copy(alpha = 1f), progress.alpha)
    val bright = androidx.compose.ui.graphics.lerp(ink, androidx.compose.ui.graphics.Color.White, .72f)
    val stops = capsuleProgressStops(start, fraction, base, progress).toMutableList()
    // Insert a tapered highlight just BEFORE the hard progress boundary.
    // Preserve the boundary's existing order at equal offsets.
    for (i in 0..12) {
        val t = i / 12f
        val position = ((end - tail + tail * t) % 1f + 1f) % 1f
        if (i == 12) continue
        stops += position to androidx.compose.ui.graphics.lerp(ink, bright, t * t)
    }
    return stops.sortedBy { it.first }
}
