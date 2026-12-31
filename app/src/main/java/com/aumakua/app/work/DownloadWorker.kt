package com.aumakua.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aumakua.app.AumakuaApp
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Single owner per task. A pause cancels network/native work, not the durable payload or
 * staged bytes. Superseded attempts must finish cleanup before a resumed attempt can run. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container get() = (applicationContext as AumakuaApp).container
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val taskId = inputData.getLong(KEY_TASK_ID, -1)
        locks.getOrPut(taskId) { Mutex() }.withLock { executeDownload(taskId) }
    }

    private suspend fun executeDownload(taskId: Long): Result = coroutineScope {
        val dao = container.db.downloadDao()
        fun currentAttempt() = applicationContext.getSharedPreferences("download_attempts", Context.MODE_PRIVATE)
            .getString(taskId.toString(), null)?.let { it == id.toString() } ?: true
        if (!currentAttempt()) return@coroutineScope Result.success()
        val task = dao.getById(taskId) ?: return@coroutineScope Result.success()
        if (task.state in setOf("PAUSED", "CANCELED", "DONE")) return@coroutineScope Result.success()
        val raw = inputData.getString(KEY_POSTS) ?: task.payload ?: return@coroutineScope Result.success()
        val quality = runCatching { SettingsRepository.Quality.valueOf(inputData.getString(KEY_QUALITY).orEmpty()) }
            .getOrDefault(SettingsRepository.Quality.HIGHEST)
        val mode = inputData.getString(KEY_MODE) ?: task.mode
        val attemptStarted = android.os.SystemClock.elapsedRealtime()
        val activeCheckpoint = java.util.concurrent.atomic.AtomicLong(attemptStarted)
        suspend fun recordActiveTime() {
            val now = android.os.SystemClock.elapsedRealtime()
            val previous = activeCheckpoint.getAndUpdate { maxOf(it, now) }
            if (now > previous) dao.addActiveTime(taskId, now - previous)
        }
        val parent = currentCoroutineContext().job
        val monitor = launch {
            while (isActive) {
                delay(300)
                if (android.os.SystemClock.elapsedRealtime() - activeCheckpoint.get() >= 3000) recordActiveTime()
                if (!currentAttempt() || dao.getById(taskId)?.state in setOf("PAUSED", "CANCELED"))
                    parent.cancel(CancellationException("Paused, canceled or superseded"))
            }
        }
        try {
            dao.updateProgress(taskId, "RUNNING", task.progress, task.doneItems)
            val value = JSONTokener(DownloadPayloads.read(File(applicationContext.filesDir, "download_payloads"), raw)).nextValue()
            val instagramWork = value is JSONArray || value is JSONObject &&
                (value.has("profile_archive") || value.optJSONArray("bundle_posts")?.length()?.let { it > 0 } == true ||
                    value.has("batch_url") && ServiceLinks.parse(value.getString("batch_url")) == null)
            if (instagramWork && !container.publicAccountMode() && container.instagramGuestCooldown.remainingMillis() > 0) {
                dao.updateProgress(taskId, "QUEUED", task.progress, task.doneItems)
                return@coroutineScope Result.retry()
            }
            when {
                value is JSONObject && value.has("bundle_posts") -> {
                    val array = value.getJSONArray("bundle_posts")
                    val posts = (0 until array.length()).map { PostInfo.fromJson(array.getJSONObject(it)) }
                    InstagramTransfer.run(this@DownloadWorker, container, taskId, posts, MODE_ZIP, quality,
                        ::currentAttempt, value.getJSONArray("bundle_external"))
                }
                value is JSONObject && value.has("profile_archive") ->
                    ProfileArchiveTransfer.run(this@DownloadWorker, container, taskId,
                        value.getString("profile_archive"), quality, ::currentAttempt, value.optBoolean("zip", true))
                value is JSONObject && value.has("external_url") ->
                    ExternalTransfer.run(this@DownloadWorker, container, taskId, value, ::currentAttempt)
                value is JSONObject && value.has("batch_url") && ServiceLinks.parse(value.getString("batch_url")) != null ->
                    ExternalTransfer.run(this@DownloadWorker, container, taskId,
                        JSONObject().put("external_url", value.getString("batch_url")), ::currentAttempt)
                else -> {
                    var posts = if (value is JSONObject && value.has("batch_url")) {
                        if (container.settings.publicRetryAfterAt > System.currentTimeMillis()) {
                            dao.updateProgress(taskId, "QUEUED", task.progress, task.doneItems)
                            return@coroutineScope Result.retry()
                        }
                        BatchResolver.resolve(container, value.getString("batch_url"))
                    } else (value as JSONArray).let { arr -> (0 until arr.length()).map { PostInfo.fromJson(arr.getJSONObject(it)) } }
                    if (posts.isEmpty()) throw AppError.NotFound
                    if (mode == MODE_FILES) {
                        posts = DownloadLauncher.isolateFiles(container, taskId, posts, quality, inputData.getBoolean(KEY_NOTIFY, false))
                        posts = posts.map { if (it.items.isEmpty()) container.sessionApi.resolveBrowserPost(it) else it }
                        posts = DownloadLauncher.isolateFiles(container, taskId, posts, quality, inputData.getBoolean(KEY_NOTIFY, false))
                    }
                    InstagramTransfer.run(this@DownloadWorker, container, taskId, posts, mode, quality, ::currentAttempt)
                }
            }
            if (inputData.getBoolean(KEY_NOTIFY, false)) NotificationHelper.notify(applicationContext,
                NotificationHelper.CHANNEL_DOWNLOADS, taskId.toInt(), task.title,
                applicationContext.getString(com.aumakua.app.R.string.status_done), route = "downloads")
            Result.success()
        } catch (e: CancellationException) {
            // WorkManager may stop us for constraints/process lifecycle. Keep staging and
            // preserve PAUSED/CANCELED as set by the user; never turn pause into failure.
            throw e
        } catch (e: Exception) {
            if ((transientConnectionFailure(e) || retryThrottled(e, runAttemptCount)) && currentAttempt() && dao.getById(taskId)?.state !in setOf("PAUSED", "CANCELED", "DONE")) {
                // Keep durable payload/staging while waiting for a connection or a
                // bounded throttling retry. Never retry login/challenge/verification here.
                val latest = dao.getById(taskId) ?: task
                dao.updateProgress(taskId, "QUEUED", latest.progress, latest.doneItems)
                return@coroutineScope Result.retry()
            }
            if (currentAttempt() && dao.getById(taskId)?.state !in setOf("PAUSED", "CANCELED")) {
                val error = AppError.fromThrowable(e)
                if (error is AppError.RateLimited) container.settings.publicRetryAfterAt = System.currentTimeMillis() + 60_000
                val failed = dao.finishActive(taskId, "FAILED", System.currentTimeMillis(), error.messageKey, error.detail, null) == 1
                if (failed && inputData.getBoolean(KEY_NOTIFY, false)) NotificationHelper.notify(applicationContext,
                    NotificationHelper.CHANNEL_ERRORS, taskId.toInt(), task.title,
                    applicationContext.getString(com.aumakua.app.R.string.downloads_notification_failed), route = "downloads")
            }
            Result.success() // a failed item must not poison a legacy WorkManager batch chain
        } finally {
            monitor.cancel()
            withContext(NonCancellable) {
                recordActiveTime()
                if (currentAttempt()) {
                    dao.getById(taskId)?.let { latest ->
                        dao.telemetry(taskId, 0, -1, latest.transferredBytes, latest.transferTotalBytes)
                    }
                    if (dao.getById(taskId)?.state == "DONE")
                        DownloadPayloads.delete(File(applicationContext.filesDir, "download_payloads"), dao.getById(taskId)?.payload)
                    if (dao.getById(taskId)?.state in setOf("CANCELED", "DONE"))
                        File(applicationContext.filesDir, "transfer_staging/$taskId").deleteRecursively()
                }
            }
        }
    }

    companion object {
        private val locks = ConcurrentHashMap<Long, Mutex>()
        const val KEY_TASK_ID = "task_id"
        const val KEY_POSTS = "posts"
        const val KEY_MODE = "mode"
        const val KEY_QUALITY = "quality"
        const val KEY_NOTIFY = "notify"
        const val MODE_FILES = "FILES"
        const val MODE_ZIP = "ZIP"
        suspend fun cleanUnused(container: com.aumakua.app.di.AppContainer, taskId: Long, manual: Boolean) {
            val initial = container.db.downloadDao().getById(taskId)
            val stage = File(container.appContext.filesDir, "transfer_staging/$taskId")
            if (!StoragePolicy.mayRemove(initial?.state, initial?.finishedAt, stage.lastModified(), System.currentTimeMillis(), manual)) return
            locks.getOrPut(taskId) { Mutex() }.withLock {
                val task = container.db.downloadDao().getById(taskId)
                val directory = File(container.appContext.filesDir, "transfer_staging/$taskId")
                if (StoragePolicy.mayRemove(task?.state, task?.finishedAt, directory.lastModified(), System.currentTimeMillis(), manual))
                    directory.deleteRecursively()
            }
        }
        suspend fun cleanRemoved(container: com.aumakua.app.di.AppContainer, task: com.aumakua.app.data.db.DownloadTaskEntity) {
            locks.getOrPut(task.id) { Mutex() }.withLock {
                if (container.db.downloadDao().getById(task.id) == null) {
                    File(container.appContext.filesDir, "transfer_staging/${task.id}").deleteRecursively()
                    DownloadPayloads.delete(File(container.appContext.filesDir, "download_payloads"), task.payload)
                }
            }
        }
        suspend fun cleanCanceled(container: com.aumakua.app.di.AppContainer, taskId: Long) {
            locks.getOrPut(taskId) { Mutex() }.withLock {
                if (container.db.downloadDao().getById(taskId)?.state == "CANCELED")
                    File(container.appContext.filesDir, "transfer_staging/$taskId").deleteRecursively()
            }
        }
        fun uniqueName(taskId: Long) = "download_$taskId"
    }
}
