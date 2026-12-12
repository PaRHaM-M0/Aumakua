package com.aumakua.app.work

import android.content.pm.ServiceInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

/** Durable semantic request → fresh metadata → native transfer/mux → validated pending output.
 * No URL from a prior extraction or Instagram cookie is supplied to the native engine. */
object ExternalTransfer {
    suspend fun run(worker: CoroutineWorker, container: AppContainer, taskId: Long, payload: JSONObject,
                    currentAttempt: () -> Boolean) {
        val dao = container.db.downloadDao()
        val task = dao.getById(taskId) ?: return
        val context = container.appContext
        val link = ServiceLinks.parse(payload.getString("external_url")) ?: throw AppError.InvalidLink("external")
        val selected = payload.optJSONArray("selected_ids")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }.orEmpty()
        fun choice(item: ExternalMedia): Int? = payload.optJSONObject("choices")?.optInt(item.id)?.takeIf { it > 0 }
            ?: payload.optInt("edge").takeIf { it > 0 }
        var zip = payload.optBoolean("zip")
        val staging = File(context.cacheDir, "external_${taskId}_${worker.id}")
        val exported = mutableListOf<Uri>()
        var success = false
        val job = currentCoroutineContext()
        suspend fun checkOwnership() {
            job.ensureActive()
            if (worker.isStopped || !currentAttempt() || dao.getById(taskId)?.state == "CANCELED")
                throw CancellationException("Canceled or superseded")
        }
        val notificationId = (taskId % 1_000_000).toInt() + 1_000_000
        fun notification(percent: Int) = NotificationHelper.progressNotification(context, notificationId,
            task.title, context.getString(R.string.status_running), percent)
        try {
            worker.setForeground(ForegroundInfo(notificationId, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
            checkOwnership()
            staging.deleteRecursively(); check(staging.mkdirs())
            val all = ExternalEngine.metadata(context, link)
            if (all.firstOrNull()?.collectionId != null) zip = true
            val media = if (selected.isEmpty()) all else all.filter { it.id in selected }
            if (media.isEmpty() || selected.isNotEmpty() && media.map { it.id }.toSet() != selected)
                throw AppError.ExternalAccessBlocked("selected-media-changed")
            if (media.any { it.isVideo && choice(it)?.let { edge -> edge !in it.resolutions(1) } == true })
                throw AppError.ExternalAccessBlocked("selected-quality-no-longer-available")
            dao.updateTotal(taskId, media.size)
            val files = mutableListOf<File>()
            for ((index, item) in media.withIndex()) {
                checkOwnership()
                var last = 0L
                val file = ExternalEngine.download(context, link, item, choice(item), File(staging, "$index")) { fraction ->
                    job.ensureActive()
                    if (worker.isStopped || !currentAttempt()) throw CancellationException("Canceled")
                    val now = System.currentTimeMillis()
                    if (now - last >= 500) {
                        last = now
                        val progress = ((index + fraction.coerceIn(0f, 1f)) / media.size * 90).toInt()
                        runBlocking { dao.updateProgress(taskId, "RUNNING", progress, index) }
                    }
                }
                if (item.isVideo) validateTracks(file, requireAudio = item.hasAudio || link.service == ServiceLinks.Service.YOUTUBE)
                files.add(file)
            }
            checkOwnership()
            val owner = media.first().collectionOwner ?: media.first().owner
            val downloadedAt = System.currentTimeMillis()
            val first = media.first()
            val outputRoot = if (first.collectionName != null)
                DownloadNames.boardRoot(owner, first.collectionName, first.collectionId, downloadedAt)
                else DownloadNames.root(DownloadNames.externalKind(link), owner, first.id, downloadedAt)
            val post = PostInfo(mediaId = "${link.service}:${media.first().id}", shortcode = null,
                permalink = link.url, type = PostType.POST, caption = media.first().caption ?: media.first().title, takenAt = null,
                receivedAt = System.currentTimeMillis(), ownerUsername = owner, ownerUrl = link.url,
                likeCount = null, commentCount = null, viewCount = null, location = null,
                taggedUsers = emptyList(), hashtags = emptyList(), thumbUrl = null,
                items = media.mapIndexed { i, item -> MediaItem(i + 1, item.isVideo, null, emptyList(), "${link.service}:${item.id}") })
            val outputNames = media.mapIndexed { i, item -> DownloadNames.media(DownloadNames.externalKind(link), item.owner, item.id, downloadedAt, i + 1, files[i].extension) }
            if (zip) {
                val (uri, output) = container.downloader.openOutput("$outputRoot.zip", "application/zip", owner)
                exported.add(uri)
                output.use { stream ->
                    if (first.collectionId == null) Packagers.writeZip(stream, listOf(post),
                        listOf(files.map { f -> f.absolutePath }), listOf(outputNames), outputRoot)
                    else {
                        val groups = media.indices.groupBy { media[it].sourceUrl ?: media[it].id }.values.toList()
                        val posts = groups.map { indexes ->
                            val item = media[indexes.first()]
                            post.copy(mediaId = "pinterest:${item.id}", permalink = item.sourceUrl ?: link.url,
                                caption = item.caption, ownerUsername = item.owner,
                                items = indexes.mapIndexed { index, global ->
                                    MediaItem(index + 1, media[global].isVideo, null, emptyList(), media[global].id)
                                })
                        }
                        Packagers.writeZip(stream, posts, groups.map { indexes -> indexes.map { files[it].absolutePath } },
                            groups.map { indexes -> indexes.map { outputNames[it] } }, outputRoot)
                    }
                }
                checkOwnership(); container.downloader.commit(uri)
            } else {
                for ((i, file) in files.withIndex()) {
                    checkOwnership()
                    val (uri, output) = container.downloader.openOutput(outputNames[i], container.downloader.mimeFor(outputNames[i]), owner)
                    exported.add(uri)
                    output.use { out -> file.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkOwnership()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                        }
                    } }
                    checkOwnership(); container.downloader.commit(uri)
                }
            }
            checkOwnership()
            container.archiveRepo.archivePost(post, exported.map { it.toString() }, container.settings.autoMetadata)
            dao.updateProgress(taskId, "RUNNING", 100, media.size)
            dao.updateFinished(taskId, "DONE", System.currentTimeMillis(), null, null, exported.first().toString())
            success = true
        } finally {
            if (!success) exported.forEach { container.downloader.discard(it) }
            staging.deleteRecursively()
        }
    }

    /** Inspect actual output tracks, not just extension or a successful subprocess exit. */
    fun validateTracks(file: File, requireAudio: Boolean) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val types = (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
            if (types.none { it.startsWith("video/") } || requireAudio && types.none { it.startsWith("audio/") })
                throw AppError.ExternalAccessBlocked("output-missing-video-or-audio")
        } finally { extractor.release() }
    }
}
