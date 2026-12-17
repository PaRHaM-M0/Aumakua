package com.aumakua.app.work

import androidx.room.withTransaction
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
        val staging = File(context.filesDir, "transfer_staging/$taskId/external")
        val exported = mutableListOf<Uri>()
        var success = false
        val job = currentCoroutineContext()
        fun checkActive() {
            job.ensureActive()
            if (worker.isStopped || !currentAttempt()) throw CancellationException("Transfer stopped")
        }
        suspend fun checkOwnership() {
            checkActive()
            if (dao.getById(taskId)?.state == "CANCELED")
                throw CancellationException("Canceled or superseded")
        }
        val notificationId = (taskId % 1_000_000).toInt() + 1_000_000
        fun notification(percent: Int) = NotificationHelper.progressNotification(context, notificationId,
            task.title, context.getString(R.string.status_running), percent)
        try {
            worker.setForeground(ForegroundInfo(notificationId, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
            checkOwnership()
            check(staging.isDirectory || staging.mkdirs())
            val all = ExternalEngine.metadata(context, link, payload.optBoolean("pinterest_rss"))
            var media = if (selected.isEmpty()) all else all.filter { it.id in selected }
            if (media.isEmpty() || selected.isNotEmpty() && media.map { it.id }.toSet() != selected)
                throw AppError.ExternalAccessBlocked("selected-media-changed")
            if (!zip && media.size > 1) {
                DownloadLauncher.splitTask(container, taskId, media.map { item ->
                    JSONObject(payload.toString()).put("selected_ids", org.json.JSONArray(listOf(item.id)))
                        .put("zip", false).toString()
                }, com.aumakua.app.core.SettingsRepository.Quality.HIGHEST, true)
                media = media.take(1)
            }
            if (media.any { it.isVideo && choice(it)?.let { edge -> edge !in it.resolutions(1) } == true })
                throw AppError.ExternalAccessBlocked("selected-quality-no-longer-available")
            dao.updateTotal(taskId, media.size)
            val files = mutableListOf<File>()
            val meter = TransferMeter(dao, taskId)
            var completedBytes = 0L
            for ((index, item) in media.withIndex()) {
                checkOwnership()
                val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                    .digest("${item.id}:${choice(item)}".toByteArray()).take(12).joinToString("") { "%02x".format(it) }
                val directory = File(staging, fingerprint).apply { mkdirs() }
                val marker = File(directory, "complete.json")
                val saved = runCatching { JSONObject(marker.readText()) }.getOrNull()
                val cached = saved?.optString("name")?.takeIf { it.matches(Regex("media\\.[A-Za-z0-9]+")) }
                    ?.let { File(directory, it) }?.takeIf { it.isFile && it.length() > 0 && it.length() == saved.optLong("size") }
                val fraction = java.util.concurrent.atomic.AtomicReference(0.0)
                val native = java.util.concurrent.atomic.AtomicReference<NativeProgress?>(null)
                val measuredAt = java.util.concurrent.atomic.AtomicLong(0)
                val file = cached ?: coroutineScope {
                    val transfer = async {
                        ExternalEngine.download(context, link,
                            if (item.audio?.lyricsInferred == true && !payload.optBoolean("embed_inferred_lyrics"))
                                item.copy(audio = item.audio.copy(lyrics = null)) else item,
                            choice(item), directory, stats = { native.set(it); measuredAt.set(android.os.SystemClock.elapsedRealtime()) }) { value ->
                            job.ensureActive()
                            if (worker.isStopped || !currentAttempt()) throw CancellationException("Canceled")
                            fraction.set(value.toDouble().coerceIn(0.0, 1.0))
                        }
                    }
                    val sampler = launch(Dispatchers.IO) {
                        while (isActive) {
                            checkOwnership()
                            val bytes = directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("media.") }
                                .sumOf { it.length() }
                            val overall = (index + fraction.get()) / media.size
                            val measured = native.get()
                            if (measured == null) meter.sample(completedBytes + bytes, -1, overall)
                            else {
                                // yt-dlp measures network bytes/s; never count local mux/copy bytes as network speed.
                                val fresh = android.os.SystemClock.elapsedRealtime() - measuredAt.get() <= 3000
                                dao.telemetry(taskId, if (fresh) measured.speed else 0, if (fresh) measured.eta else -1,
                                    completedBytes + measured.bytes, measured.total)
                            }
                            dao.updateProgress(taskId, "RUNNING", (overall * 90).toInt(), index)
                            runCatching { androidx.core.app.NotificationManagerCompat.from(context)
                                .notify(notificationId, notification((overall * 90).toInt())) }
                            delay(500)
                        }
                    }
                    try { transfer.await() } finally { sampler.cancelAndJoin() }
                }
                if (item.audio != null) validateAudio(file, item.audio.select(choice(item)))
                if (item.isVideo) validateTracks(file, requireAudio = item.hasAudio || link.service == ServiceLinks.Service.YOUTUBE)
                marker.writeText(JSONObject().put("name", file.name).put("size", file.length()).toString())
                completedBytes += file.length()
                dao.updateProgress(taskId, "RUNNING", ((index + 1.0) / media.size * 90).toInt(), index + 1)
                files.add(file)
            }
            dao.telemetry(taskId, 0, -1, completedBytes, completedBytes)
            checkOwnership()
            val owner = media.first().collectionOwner ?: media.first().owner
            val downloadedAt = task.createdAt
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
                        listOf(files.map { f -> f.absolutePath }), listOf(outputNames), outputRoot, checkActive = ::checkActive)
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
                            groups.map { indexes -> indexes.map { outputNames[it] } }, outputRoot,
                            exportNotes = first.unavailableSources.takeIf { it.isNotEmpty() }?.let { references ->
                                "Board reported ${first.collectionExpected} pins; complete resolved collection matched that count.\n" +
                                    "Unavailable references from alternate listing (not downloaded):\n" + references.joinToString("\n")
                            }, checkActive = ::checkActive)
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
            // Archive rows and terminal state must commit together. A concurrent pause
            // winning the CAS rolls back archive writes before pending output is discarded.
            withContext(NonCancellable) {
                container.db.withTransaction {
                    container.archiveRepo.archivePost(post, exported.map { it.toString() }, container.settings.autoMetadata)
                    dao.updateProgress(taskId, "RUNNING", 100, media.size)
                    if (dao.finishActive(taskId, "DONE", System.currentTimeMillis(), null, null, exported.first().toString()) != 1)
                        throw CancellationException("Task paused before publication")
                }
                success = true
            }
        } finally {
            if (!success) exported.forEach { container.downloader.discard(it) }
            withContext(NonCancellable) {
                if (success || currentAttempt() && dao.getById(taskId)?.state == "CANCELED") staging.parentFile?.deleteRecursively()
            }
        }
    }

    /** Read the delivered stream's bitrate, falling back to MPEG frame analysis for MP3. */
    fun actualAudioBitrate(file: File): Int? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val audio = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .filter { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            if (audio.size != 1) return null
            val format = audio.single()
            val reported = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) format.getInteger(MediaFormat.KEY_BIT_RATE) else 0
            if (reported > 0) return reported
            return if (format.getString(MediaFormat.KEY_MIME) == "audio/mpeg")
                Mp3Quality.averageKbps(file)?.times(1000) else null
        } finally { extractor.release() }
    }

    /** Validate the delivered source quality before publication; never upscale or relabel it. */
    fun validateAudio(file: File, selected: SoundCloudFormat) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val tracks = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val audio = tracks.filter { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            if (audio.size != 1 || tracks.any {
                    val type = it.getString(MediaFormat.KEY_MIME).orEmpty()
                    !type.startsWith("audio/") && type !in setOf("video/jpeg", "image/jpeg", "image/png")
                }) throw AppError.ExternalAccessBlocked("soundcloud-invalid-audio-output")
            val format = audio.single()
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            val lossless = selected.original && selected.lossless && mime in setOf("audio/flac", "audio/raw")
            val measuredBitrate = actualAudioBitrate(file) ?: 0
            val selectedFloor = selected.kbps?.times(900) ?: 0 // allow small container/decoder reporting variance
            val requiredBitrate = maxOf(SoundCloudAudio.MIN_SOURCE_KBPS * 1000, selectedFloor)
            if (!lossless && measuredBitrate < requiredBitrate)
                throw AppError.ExternalAccessBlocked("soundcloud-output-bitrate-below-source")
        } finally { extractor.release() }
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
