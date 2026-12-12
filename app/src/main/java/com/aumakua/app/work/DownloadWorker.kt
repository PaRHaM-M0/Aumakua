package com.aumakua.app.work

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import com.aumakua.app.AumakuaApp
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.LocaleHelper
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.engine.Packagers
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.QualitySelector
import org.json.JSONArray
import java.io.File
import java.util.concurrent.CancellationException

/**
 * Executes one download task (single/group files or a ZIP) with progress,
 * cancellation, archiving and result notification.
 */
class DownloadWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val container get() = (applicationContext as AumakuaApp).container

    override suspend fun doWork(): Result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { executeDownload() }

    private suspend fun executeDownload(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        fun currentAttempt(): Boolean = applicationContext.getSharedPreferences("download_attempts", Context.MODE_PRIVATE)
            .getString(taskId.toString(), null)?.let { it == id.toString() } ?: true
        if (!currentAttempt()) return Result.success()
        val postsJson = inputData.getString(KEY_POSTS)
            ?: container.db.downloadDao().getById(taskId)?.payload
            ?: return Result.success()
        val mode = inputData.getString(KEY_MODE) ?: MODE_FILES
        val qualityName = inputData.getString(KEY_QUALITY)
            ?: SettingsRepository.Quality.HIGHEST.name
        val shouldNotify = inputData.getBoolean(KEY_NOTIFY, false)

        val settings = container.settings
        val localeCtx = LocaleHelper.wrap(applicationContext, settings.language)
        val quality = runCatching {
            SettingsRepository.Quality.valueOf(qualityName)
        }.getOrDefault(SettingsRepository.Quality.HIGHEST)

        val dao = container.db.downloadDao()
        val task = dao.getById(taskId) ?: return Result.success()
        if (task.state == "CANCELED") return Result.success()
        val posts = try {
            dao.updateProgress(taskId, "RUNNING", 0, 0)
            val json = com.aumakua.app.engine.DownloadPayloads.read(
                File(applicationContext.filesDir, "download_payloads"), postsJson)
            val value = org.json.JSONTokener(json).nextValue()
            if (value is org.json.JSONObject && value.has("external_url")) {
                ExternalTransfer.run(this@DownloadWorker, container, taskId, value, ::currentAttempt)
                return Result.success()
            } else if (value is org.json.JSONObject && value.has("batch_url") &&
                com.aumakua.app.engine.ServiceLinks.parse(value.getString("batch_url")) != null) {
                ExternalTransfer.run(this@DownloadWorker, container, taskId,
                    org.json.JSONObject().put("external_url", value.getString("batch_url")), ::currentAttempt)
                return Result.success()
            } else if (value is org.json.JSONObject && value.has("batch_url")) {
                if (settings.publicRetryAfterAt > System.currentTimeMillis()) {
                    dao.updateProgress(taskId, "QUEUED", 0, 0)
                    return Result.retry()
                }
                com.aumakua.app.engine.BatchResolver.resolve(container, value.getString("batch_url"))
            } else {
                val arr = value as JSONArray
                (0 until arr.length()).map { PostInfo.fromJson(arr.getJSONObject(it)) }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (!currentAttempt()) return Result.success()
            if (e is AppError.RateLimited) settings.publicRetryAfterAt = System.currentTimeMillis() + 60_000L
            fail(dao, taskId, task.title, AppError.fromThrowable(e), shouldNotify, localeCtx)
            // A failed batch item does not fail the WorkManager chain.
            return Result.success()
        }
        if (posts.isEmpty()) {
            fail(dao, taskId, task.title, AppError.NotFound, shouldNotify, localeCtx)
            return Result.success()
        }
        if (isStopped || !currentAttempt() || dao.getById(taskId)?.state == "CANCELED") return Result.success()

        dao.updateProgress(taskId, "RUNNING", 0, 0)
        if (shouldNotify) {
            NotificationHelper.notify(
                localeCtx,
                NotificationHelper.CHANNEL_DOWNLOADS,
                taskId.toInt(),
                task.title,
                localeCtx.getString(R.string.status_running),
                route = "downloads",
            )
        }

        val totalItems = posts.sumOf { it.items.size }
        dao.updateTotal(taskId, totalItems)
        var doneItems = 0
        var lastUpdate = 0L
        val savedPaths = mutableMapOf<Int, MutableList<String>>() // postIndex → paths

        fun reportProgress(overallFraction: Float) {
            val overall = (overallFraction * 100).toInt().coerceIn(0, 100)
            val now = System.currentTimeMillis()
            if (now - lastUpdate > 400 || overall == 100) {
                if (!currentAttempt() || kotlinx.coroutines.runBlocking { dao.getById(taskId)?.state == "CANCELED" })
                    throw CancellationException("canceled by user")
                lastUpdate = now
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        dao.updateProgress(taskId, "RUNNING", overall, doneItems)
                    }
                }
                if (shouldNotify) {
                    val n = NotificationHelper.progressNotification(
                        localeCtx,
                        taskId.toInt(),
                        task.title,
                        localeCtx.getString(R.string.downloads_progress, overall),
                        overall,
                    )
                    runCatching {
                        androidx.core.app.NotificationManagerCompat.from(localeCtx)
                            .notify(taskId.toInt(), n)
                    }
                }
            }
        }

        val cacheDir = File(applicationContext.cacheDir, "dl_$taskId")
        try {
            val zipMode = mode == MODE_ZIP
            if (zipMode) cacheDir.mkdirs()

            var fallbackSeen = false
            posts.forEachIndexed { pi, post ->
                val pageName = post.ownerUsername.ifBlank { "post" }
                val code = post.shortcode ?: post.mediaId?.takeLast(8) ?: "media"
                post.items.forEachIndexed { ii, item ->
                    if (isStopped) throw CancellationException("stopped")
                    val url = if (item.isVideo) {
                        val sel = QualitySelector.choose(item.videoVariants, quality)
                        if (sel == null) {
                            throw AppError.Unknown("no video rendition")
                        }
                        if (sel.fallback) fallbackSeen = true
                        sel.url
                    } else {
                        item.imageUrl ?: throw AppError.Unknown("no image url")
                    }
                    val fileName = Packagers.mediaFileName(
                        page = pageName,
                        code = code,
                        index = item.index,
                        isVideo = item.isVideo,
                        url = url,
                    )
                    val listener = MediaDownloaderProgress { bytes, total ->
                        val frac = if (total > 0) bytes.toFloat() / total else 0f
                        reportProgress((doneItems + frac) / totalItems.toFloat())
                    }
                    if (zipMode) {
                        val target = File(cacheDir, Packagers.zipMediaFileName(pi, ii, post.items.size, fileName))
                        downloadToCache(url, target, listener)
                        savedPaths.getOrPut(pi) { mutableListOf() }.add(target.absolutePath)
                    } else {
                        val uri = container.downloader.download(
                            url = url,
                            displayName = fileName,
                            ownerUsername = post.ownerUsername,
                            mime = Packagers.mimeForExtension(
                                fileName.substringAfterLast('.', "bin"),
                            ),
                            itemIndex = doneItems + 1,
                            itemCount = totalItems,
                            cancelled = { isStopped },
                            progress = { bytes, total, _, _ ->
                                listener.onProgress(bytes, total)
                            },
                        )
                        savedPaths.getOrPut(pi) { mutableListOf() }.add(uri.toString())
                    }
                    doneItems++
                    reportProgress(doneItems / totalItems.toFloat())
                }
            }

            var outputPath: String? = null
            if (zipMode) {
                val first = posts.first()
                val root = Packagers.zipRootName(
                    page = first.ownerUsername,
                    id = first.shortcode ?: first.mediaId?.takeLast(10),
                    epochMillis = System.currentTimeMillis(),
                    calendar = settings.calendarType,
                    locale = localeCtx.resources.configuration.locales[0],
                )
                val zipName = Packagers.zipFileName(root)
                val (uri, out) = container.downloader.openOutput(zipName, "application/zip", first.ownerUsername)
                try {
                    val fileNames = posts.mapIndexed { pi, post ->
                        savedPaths[pi].orEmpty().map { File(it).name }
                    }
                    Packagers.writeZip(
                        out = out,
                        posts = posts,
                        files = posts.indices.map { pi -> savedPaths[pi].orEmpty() },
                        fileNames = fileNames,
                        rootName = root,
                    )
                    out.close()
                    container.downloader.commit(uri)
                    outputPath = uri.toString()
                } catch (t: Throwable) {
                    runCatching { out.close() }
                    container.downloader.discard(uri)
                    throw t
                }
            } else {
                outputPath = savedPaths.values.flatten().firstOrNull()
            }

            // Archive metadata for every post.
            posts.forEachIndexed { pi, post ->
                container.archiveRepo.archivePost(
                    post = post,
                    localPaths = savedPaths[pi].orEmpty(),
                    autoMetadata = settings.autoMetadata,
                )
            }

            dao.updateFinished(
                id = taskId,
                state = "DONE",
                now = System.currentTimeMillis(),
                errorKey = if (fallbackSeen) "quality_fallback" else null,
                errorDetail = null,
                outputPath = outputPath,
            )
            if (shouldNotify) {
                NotificationHelper.notify(
                    localeCtx,
                    NotificationHelper.CHANNEL_DOWNLOADS,
                    taskId.toInt(),
                    task.title,
                    localeCtx.getString(
                        R.string.notif_download_done_text,
                        outputPath?.substringAfterLast('/') ?: task.title,
                    ),
                    route = "downloads",
                )
            }
            return Result.success()
        } catch (c: CancellationException) {
            if (!currentAttempt()) return Result.success()
            dao.updateFinished(
                id = taskId,
                state = "CANCELED",
                now = System.currentTimeMillis(),
                errorKey = null,
                errorDetail = null,
                outputPath = null,
            )
            cacheDir.deleteRecursively()
            return Result.success()
        } catch (e: AppError) {
            fail(dao, taskId, task.title, e, shouldNotify, localeCtx)
            cacheDir.deleteRecursively()
            return Result.success()
        } catch (t: Throwable) {
            fail(
                dao, taskId, task.title,
                AppError.fromThrowable(t), shouldNotify, localeCtx,
            )
            cacheDir.deleteRecursively()
            return Result.success()
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    private fun fail(
        dao: com.aumakua.app.data.db.DownloadDao,
        taskId: Long,
        title: String,
        error: AppError,
        shouldNotify: Boolean,
        localeCtx: Context,
    ) {
        kotlinx.coroutines.runBlocking {
            dao.updateFinished(
                id = taskId,
                state = "FAILED",
                now = System.currentTimeMillis(),
                errorKey = error.messageKey,
                errorDetail = error.detail,
                outputPath = null,
            )
        }
        if (shouldNotify) {
            NotificationHelper.notify(
                localeCtx,
                NotificationHelper.CHANNEL_DOWNLOADS,
                taskId.toInt(),
                title,
                localeCtx.getString(
                    R.string.notif_download_failed_text,
                    title,
                    localeCtx.getString(
                        when (error.messageKey) {
                            "err_external_access_blocked" -> R.string.external_access_error
                            "err_private" -> R.string.err_private
                            "err_deleted" -> R.string.err_deleted
                            "err_not_found" -> R.string.err_not_found
                            "err_login_required" -> R.string.err_login_required
                            "err_rate_limited" -> R.string.err_rate_limited
                            "error_network" -> R.string.error_network
                            else -> R.string.error_generic
                        },
                    ),
                ),
                route = "downloads",
            )
        }
    }

    private fun downloadToCache(url: String, target: File, listener: MediaDownloaderProgress) {
        okhttp3.Request.Builder().url(url)
            .header("User-Agent", com.aumakua.app.engine.Http.WEB_USER_AGENT)
            .header("Referer", "https://www.instagram.com/")
            .get().build().let { com.aumakua.app.engine.Http.client.newCall(it).execute() }
            .use { resp ->
                if (!resp.isSuccessful) throw AppError.fromHttp(resp.code, null)
                val body = resp.body ?: throw AppError.Unknown("empty body")
                val total = body.contentLength()
                target.outputStream().use { out ->
                    val src = body.source()
                    val buf = ByteArray(64 * 1024)
                    var written = 0L
                    while (true) {
                        if (isStopped) throw CancellationException("stopped")
                        val r = src.read(buf, 0, buf.size)
                        if (r == -1) break
                        out.write(buf, 0, r)
                        written += r
                        listener.onProgress(written, total)
                    }
                }
            }
    }

    fun interface MediaDownloaderProgress {
        fun onProgress(bytes: Long, total: Long)
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_POSTS = "posts"
        const val KEY_MODE = "mode"
        const val KEY_QUALITY = "quality"
        const val KEY_NOTIFY = "notify"
        const val MODE_FILES = "FILES"
        const val MODE_ZIP = "ZIP"

        fun uniqueName(taskId: Long) = "download_$taskId"
    }
}
