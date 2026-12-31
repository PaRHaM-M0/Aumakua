package com.aumakua.app.work

import androidx.room.withTransaction
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.*
import kotlinx.coroutines.*
import java.io.File

/** Download to durable private staging, then publish. Pausing rolls back exports but keeps
 * verified completed files and resumable partial files, for both ZIP and individual modes. */
object InstagramTransfer {
    internal fun thumbnailReferer(source: String): String {
        val url = runCatching { java.net.URI(source) }.getOrNull()
        return if (url?.scheme == "https" && !url.host.isNullOrBlank()) "https://${url.host}/" else "https://www.instagram.com/"
    }

    suspend fun run(worker: CoroutineWorker, container: AppContainer, taskId: Long, posts: List<PostInfo>,
                    mode: String, quality: SettingsRepository.Quality, currentAttempt: () -> Boolean,
                    external: org.json.JSONArray = org.json.JSONArray(),
                    externalMetadata: suspend (ServiceLinks.Link) -> List<ExternalMedia> = { ExternalEngine.metadata(container.appContext, it) },
                    externalDownload: suspend (ServiceLinks.Link, ExternalMedia, Int?, File, (Float) -> Unit) -> File =
                        { link, item, edge, directory, progress -> ExternalEngine.download(container.appContext, link, item, edge, directory, progress = progress) }) {
        val dao = container.db.downloadDao()
        val task = dao.getById(taskId) ?: return
        val staging = File(container.appContext.filesDir, "transfer_staging/$taskId/instagram")
        staging.mkdirs()
        val job = currentCoroutineContext()
        fun check() {
            job.ensureActive()
            if (worker.isStopped || !currentAttempt()) throw CancellationException("Transfer stopped")
        }
        // Bundle tasks know their explicitly selected external IDs before transfer. Include them
        // up front so the queued task and selection UI agree; legacy all-media rows (empty IDs)
        // are counted as metadata is discovered below.
        var totalItems = DownloadUnits.bundleItemCount(posts, (0 until external.length()).map { index ->
            external.optJSONObject(index)?.optJSONArray("selected_ids")?.length() ?: 0
        })
        val resolvedPosts = mutableListOf<PostInfo>()
        dao.updateTotal(taskId, totalItems)
        val context = container.appContext
        val nid = (taskId % 1_000_000).toInt() + 1_000_000
        worker.setForeground(ForegroundInfo(nid, NotificationHelper.progressNotification(context, nid,
            task.title, context.getString(R.string.status_running), task.progress), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        val files = mutableListOf<List<String>>()
        val names = mutableListOf<List<String>>()
        val outputs = mutableListOf<Uri>()
        var success = false
        var done = 0
        var completedBytes = 0L
        var lastProgress = 0L
        val meter = TransferMeter(dao, taskId)
        try {
            for ((pi, summary) in posts.withIndex()) {
                check()
                val metadata = File(staging, "${pi}.post.json")
                val post = if (summary.items.isNotEmpty()) summary else if (metadata.isFile && System.currentTimeMillis() - metadata.lastModified() < 15 * 60_000L)
                    PostInfo.fromJson(org.json.JSONObject(metadata.readText())) else
                    container.sessionApi.resolveBrowserPost(summary).also { resolved ->
                        val atomic = android.util.AtomicFile(metadata)
                        val stream = atomic.startWrite()
                        try { stream.write(resolved.toJson().toString().toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
                        catch (t: Throwable) { atomic.failWrite(stream); throw t }
                    }
                if (post.items.isEmpty()) throw AppError.PublicAccessBlocked("profile-post-media-missing")
                resolvedPosts += post
                totalItems += post.items.size - maxOf(1, summary.items.size, summary.sourceItemCount)
                dao.updateTotal(taskId, totalItems)
                val paths = mutableListOf<String>()
                val postNames = mutableListOf<String>()
                for ((ii, item) in post.items.withIndex()) {
                    check()
                    val selection = if (item.isVideo) QualitySelector.choose(item.videoVariants, quality) else null
                    val url = if (item.isVideo) selection?.url else item.imageUrl
                    if (url == null) throw AppError.Unknown("Missing media rendition")
                    val name = DownloadNames.media(post.type.name.lowercase(java.util.Locale.ROOT), post.ownerUsername,
                        post.shortcode ?: post.mediaId, task.createdAt, item.index, Packagers.extensionFor(url, item.isVideo))
                    val target = File(staging, "${pi}_${ii}.${Packagers.extensionFor(url, item.isVideo)}")
                    val marker = File(target.path + ".complete")
                    val expected = runCatching { marker.readText().toLong() }.getOrNull()
                    if (expected == null || expected <= 0 || expected != target.length()) {
                        marker.delete()
                        ResumableFile.downloadCancellable(Http.client, url, target, mapOf("User-Agent" to Http.WEB_USER_AGENT,
                            "Referer" to if (com.aumakua.app.engine.AnonymousStories.isProxy(url)) com.aumakua.app.engine.AnonymousStories.ORIGIN
                                else if (task.kind == "THUMBNAIL") thumbnailReferer(post.permalink) else "https://www.instagram.com/"), ::check) { bytes, total ->
                            check()
                            val fraction = if (total > 0) bytes.toDouble() / total else 0.0
                            meter.sample(completedBytes + bytes, if (totalItems == 1 && total > 0) total else -1,
                                (done + fraction) / totalItems)
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastProgress >= 500) {
                                lastProgress = now
                                val percent = ((done + fraction) / totalItems * 95).toInt()
                                runBlocking { dao.updateProgress(taskId, "RUNNING", percent, done) }
                                runCatching { androidx.core.app.NotificationManagerCompat.from(context).notify(nid,
                                    NotificationHelper.progressNotification(context, nid, task.title,
                                        context.getString(R.string.status_running), percent)) }
                            }
                        }
                        if (item.isVideo) ExternalTransfer.validateTracks(target, requireAudio = false)
                        else {
                            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeFile(target.absolutePath, bounds)
                            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw AppError.Unknown("Invalid image response")
                        }
                        marker.writeText(target.length().toString())
                    }
                    completedBytes += target.length()
                    done++
                    dao.updateProgress(taskId, "RUNNING", (done.toDouble() / totalItems * 95).toInt(), done)
                    paths.add(target.absolutePath)
                    postNames.add(name)
                }
                files.add(paths); names.add(postNames)
            }
            // All providers stage into this job; publish exactly once after every
            // selected member succeeds. A retry reuses verified files, not another ZIP.
            val seenExternal = mutableSetOf<String>()
            for (sourceIndex in 0 until external.length()) {
                check()
                val source = external.getJSONObject(sourceIndex)
                val link = ServiceLinks.parse(source.getString("external_url")) ?: throw AppError.InvalidLink("bundle-source")
                val ids = source.getJSONArray("selected_ids").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                val media = externalMetadata(link).filter { ids.isEmpty() || it.id in ids }
                if (media.isEmpty() || ids.isNotEmpty() && media.map { it.id }.toSet() != ids)
                    throw AppError.ExternalAccessBlocked("selected-media-changed")
                for (item in media) {
                    check()
                    if (!seenExternal.add("${link.service}:${item.id}")) {
                        // The selected-ID count was included in the initial job total. A canonical
                        // duplicate contributes one transfer unit, not one unit per source alias.
                        if (ids.isNotEmpty()) { totalItems--; dao.updateTotal(taskId, totalItems) }
                        continue
                    }
                    // Older bundle payloads may request every item with no explicit IDs. Their
                    // final count cannot be known until metadata is fetched.
                    if (ids.isEmpty()) { totalItems++; dao.updateTotal(taskId, totalItems) }
                    val dir = File(staging, "external_${sourceIndex}_${done}").apply { mkdirs() }
                    val marker = File(dir, "complete.json")
                    val saved = runCatching { org.json.JSONObject(marker.readText()) }.getOrNull()
                    val cached = saved?.optString("name")?.takeIf { it.matches(Regex("media\\.[A-Za-z0-9]+")) }
                        ?.let { File(dir, it) }?.takeIf { it.length() > 0 && it.length() == saved.optLong("size") }
                    val edge = source.optJSONObject("choices")?.optInt(item.id)?.takeIf { it > 0 }
                    val file = cached ?: externalDownload(link, item, edge, dir) { fraction ->
                        check()
                        runBlocking { dao.updateProgress(taskId, "RUNNING", ((done + fraction) / totalItems * 90).toInt(), done) }
                    }
                    if (item.isVideo) ExternalTransfer.validateTracks(file, item.hasAudio || link.service == ServiceLinks.Service.YOUTUBE)
                    else {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw AppError.Unknown("Invalid image response")
                    }
                    marker.writeText(org.json.JSONObject().put("name", file.name).put("size", file.length()).toString())
                    resolvedPosts += PostInfo("${link.service}:${item.id}", null, item.sourceUrl ?: link.url, PostType.POST,
                        item.caption, null, task.createdAt, item.owner, link.url, null, null, null, null, emptyList(), emptyList(),
                        listOf(MediaItem(1, item.isVideo, null, emptyList(), item.id)), item.thumbnail)
                    files += listOf(file.absolutePath)
                    names += listOf(DownloadNames.media(link.service.name.lowercase(), item.owner, item.id, task.createdAt, 1, file.extension))
                    completedBytes += file.length(); done++
                }
            }
            check()
            dao.telemetry(taskId, 0, -1, completedBytes, completedBytes)
            if (mode == DownloadWorker.MODE_ZIP) {
                val first = resolvedPosts.first()
                val archivePart = Regex("#archive=[0-9]+:([0-9]+)$").find(task.source)?.groupValues?.get(1)
                val root = if (archivePart != null) Packagers.sanitizeFileName(
                    "${first.ownerUsername}_${archivePart.padStart(3, '0')}")
                    else DownloadNames.root(first.type.name.lowercase(java.util.Locale.ROOT), first.ownerUsername,
                        first.shortcode ?: first.mediaId, task.createdAt)
                val zipPageId = if (resolvedPosts.size == 1) DownloadNames.pageId(resolvedPosts.single()) else "batch"
                val (uri, out) = container.downloader.openOutput(
                    Packagers.zipFileName(root), "application/zip", first.ownerUsername, zipPageId)
                outputs.add(uri)
                out.use { Packagers.writeZip(it, resolvedPosts, files, names, root, checkActive = ::check) }
                check()
            } else {
                resolvedPosts.forEachIndexed { pi, post ->
                    files[pi].forEachIndexed { ii, path ->
                        check()
                        val name = names[pi][ii]
                        val (uri, out) = container.downloader.openOutput(name, container.downloader.mimeFor(name),
                            post.ownerUsername, DownloadNames.pageId(post))
                        outputs.add(uri)
                        out.use { output -> File(path).inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                check()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                            }
                        } }
                    }
                }
            }
            check()
            outputs.forEach { container.downloader.commit(it) }
            withContext(NonCancellable) {
                container.db.withTransaction {
                    var offset = 0
                    resolvedPosts.forEachIndexed { pi, post ->
                        val local = if (mode == DownloadWorker.MODE_ZIP) outputs.map { it.toString() }
                            else outputs.subList(offset, offset + files[pi].size).map { it.toString() }
                        container.archiveRepo.archivePost(post, local, container.settings.autoMetadata)
                        offset += files[pi].size
                    }
                    dao.updateProgress(taskId, "RUNNING", 100, totalItems)
                    if (dao.finishActive(taskId, "DONE", System.currentTimeMillis(), null, null, outputs.first().toString()) != 1)
                        throw CancellationException("Task paused before publication")
                }
                success = true
            }
        } finally {
            if (!success) outputs.forEach { container.downloader.discard(it) }
            withContext(NonCancellable) {
                if (success || currentAttempt() && dao.getById(taskId)?.state == "CANCELED") staging.parentFile?.deleteRecursively()
                dao.getById(taskId)?.let { latest ->
                    dao.telemetry(taskId, 0, -1, maxOf(completedBytes, latest.transferredBytes),
                        if (success) completedBytes else latest.transferTotalBytes)
                }
            }
        }
    }
}
