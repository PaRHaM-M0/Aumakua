package com.aumakua.app.work

import androidx.room.withTransaction
import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import org.json.JSONArray

/**
 * Single entry point for creating a download task + enqueueing the worker.
 * Used by the preview screen, monitor auto-download and retry.
 */
object DownloadLauncher {

    data class Request(
        val posts: List<PostInfo>,
        val title: String,
        val source: String,
        val kind: String,
        val mode: String,
        val quality: SettingsRepository.Quality,
        val notify: Boolean,
    )

    suspend fun launchProfileArchive(container: AppContainer, username: String, zip: Boolean = true): Long {
        require(com.aumakua.app.engine.LinkParser.looksLikeUsername(username) == username)
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.aumakua.app.engine.DownloadPayloads.save(java.io.File(container.appContext.filesDir, "download_payloads"),
                org.json.JSONObject().put("profile_archive", username).put("zip", zip).toString())
        }
        val id = container.db.downloadDao().insert(DownloadTaskEntity(
            title = container.appContext.getString(com.aumakua.app.R.string.profile_archive_scan, username),
            source = "https://www.instagram.com/$username/", kind = "PROFILE_SCAN", state = "QUEUED",
            progress = 0, totalItems = 0, doneItems = 0, errorKey = null, errorDetail = null,
            outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = null,
            payload = payload, mode = if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES))
        enqueue(container.appContext, id, if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES, container.settings.defaultQuality, true)
        return id
    }

    suspend fun launch(container: AppContainer, request: Request): Long {
        require(request.posts.isNotEmpty())
        val groups = com.aumakua.app.engine.DownloadUnits.groups(request.posts, request.mode == DownloadWorker.MODE_ZIP)
        if (groups.size > 1) {
            var firstId = -1L
            groups.forEachIndexed { index, posts ->
                val id = launch(container, request.copy(posts = posts, title = "${request.title} · ${index + 1}/${groups.size}"))
                if (firstId == -1L) firstId = id
            }
            return firstId
        }
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.aumakua.app.engine.DownloadPayloads.save(
                java.io.File(container.appContext.filesDir, "download_payloads"),
                JSONArray(request.posts.map { it.toJson() }).toString())
        }
        val taskId = container.db.downloadDao().insert(
            DownloadTaskEntity(
                title = request.title,
                source = request.source,
                kind = request.kind,
                state = "QUEUED",
                progress = 0,
                totalItems = com.aumakua.app.engine.DownloadUnits.selectedItemCount(
                    request.posts, request.posts.indices.toSet()),
                doneItems = 0,
                errorKey = null,
                errorDetail = null,
                outputPath = null,
                createdAt = System.currentTimeMillis(),
                finishedAt = null,
                payload = payload,
                mode = request.mode,
            ),
        )
        enqueue(
            context = container.appContext,
            taskId = taskId,
            mode = request.mode,
            quality = request.quality,
            notify = request.notify,
        )
        return taskId
    }

    /** A single user ZIP action owns one durable task, across accounts/providers. */
    suspend fun launchBundle(container: AppContainer, posts: List<PostInfo>, external: List<org.json.JSONObject>, title: String): Long {
        require(posts.isNotEmpty() || external.isNotEmpty())
        val body = org.json.JSONObject().put("bundle_posts", JSONArray(posts.map { it.toJson() }))
            .put("bundle_external", JSONArray(external))
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.aumakua.app.engine.DownloadPayloads.save(java.io.File(container.appContext.filesDir, "download_payloads"), body.toString())
        }
        val id = container.db.downloadDao().insert(DownloadTaskEntity(title = title, source = "batch-preview", kind = "ZIP",
            state = "QUEUED", progress = 0, totalItems = com.aumakua.app.engine.DownloadUnits.bundleItemCount(
                posts, external.map { source -> source.optJSONArray("selected_ids")?.length() ?: 0 }), doneItems = 0,
            errorKey = null, errorDetail = null, outputPath = null, createdAt = System.currentTimeMillis(),
            finishedAt = null, payload = payload, mode = DownloadWorker.MODE_ZIP))
        enqueue(container.appContext, id, DownloadWorker.MODE_ZIP, SettingsRepository.Quality.HIGHEST, true)
        return id
    }

    suspend fun launchExternal(container: AppContainer, url: String, title: String, selected: Set<String>,
                               choices: Map<String, Int>, zip: Boolean, rssPhotos: Boolean = false, embedInferredLyrics: Boolean = false): Long {
        require(com.aumakua.app.engine.ServiceLinks.parse(url) != null)
        if (!zip && selected.size != 1) {
            val link = com.aumakua.app.engine.ServiceLinks.parse(url)!!
            val all = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.aumakua.app.engine.ExternalEngine.metadata(container.appContext, link, rssPhotos)
            }
            val media = if (selected.isEmpty()) all else all.filter { it.id in selected }
            require(media.isNotEmpty() && (selected.isEmpty() || media.map { it.id }.toSet() == selected))
            if (media.size > 1) {
                var firstId = -1L
                media.forEachIndexed { index, item ->
                    val id = launchExternal(container, url, "$title · ${index + 1}/${media.size}", setOf(item.id), choices, false, rssPhotos, embedInferredLyrics)
                    if (firstId == -1L) firstId = id
                }
                return firstId
            }
        }
        val body = org.json.JSONObject().put("external_url", url).put("selected_ids", JSONArray(selected.toList()))
            .put("choices", org.json.JSONObject(choices)).put("zip", zip).put("pinterest_rss", rssPhotos)
            .put("embed_inferred_lyrics", embedInferredLyrics)
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.aumakua.app.engine.DownloadPayloads.save(java.io.File(container.appContext.filesDir, "download_payloads"), body.toString())
        }
        val mode = if (zip) DownloadWorker.MODE_ZIP else DownloadWorker.MODE_FILES
        val id = container.db.downloadDao().insert(DownloadTaskEntity(title = title, source = url, kind = "EXTERNAL",
            state = "QUEUED", progress = 0, totalItems = 0, doneItems = 0, errorKey = null, errorDetail = null,
            outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = null, payload = payload, mode = mode))
        enqueue(container.appContext, id, mode, SettingsRepository.Quality.HIGHEST, true)
        return id
    }

    /** Expand legacy/batch tasks without a fake parent download or a shared retry payload. */
    internal suspend fun isolateFiles(container: AppContainer, taskId: Long, posts: List<PostInfo>,
                                      quality: SettingsRepository.Quality, notify: Boolean): List<PostInfo> {
        val units = com.aumakua.app.engine.DownloadUnits.posts(posts)
        if (units.size <= 1) return units
        val first = listOf(units.first())
        splitTask(container, taskId, units.map { JSONArray(listOf(it.toJson())).toString() }, quality, notify)

        return first
    }

    /** Persist all retry payloads and task rows atomically before scheduling any child. */
    internal suspend fun splitTask(container: AppContainer, taskId: Long, bodies: List<String>,
                                   quality: SettingsRepository.Quality, notify: Boolean) {
        require(bodies.size > 1)
        val directory = java.io.File(container.appContext.filesDir, "download_payloads")
        val payloads = mutableListOf<String>()
        val ids = mutableListOf<Long>()
        var committed = false
        try {
            bodies.forEach { payloads.add(com.aumakua.app.engine.DownloadPayloads.save(directory, it)) }
            container.db.withTransaction {
                val dao = container.db.downloadDao()
                val task = checkNotNull(dao.getById(taskId))
                check(task.state == "RUNNING") { "Task no longer running" }
                dao.update(task.copy(payload = payloads.first(), totalItems = 1,
                    title = "${task.title} · 1/${bodies.size}"))
                payloads.drop(1).forEachIndexed { index, payload ->
                    ids.add(dao.insert(task.copy(id = 0, payload = payload, totalItems = 1,
                        title = "${task.title} · ${index + 2}/${bodies.size}", state = "QUEUED",
                        progress = 0, doneItems = 0, outputPath = null, finishedAt = null,
                        errorKey = null, errorDetail = null, bytesPerSecond = 0, etaSeconds = -1,
                        transferredBytes = 0, transferTotalBytes = -1, activeMillis = 0, averageBytesPerSecond = 0)))
                }
                val preferences = container.appContext.getSharedPreferences("download_quality", Context.MODE_PRIVATE).edit()
                ids.forEach { preferences.putString(it.toString(), quality.name) }
                check(preferences.commit())
            }
            committed = true
            ids.forEach { enqueue(container.appContext, it, DownloadWorker.MODE_FILES, quality, notify) }
        } finally {
            if (!committed) payloads.forEach { com.aumakua.app.engine.DownloadPayloads.delete(directory, it) }
        }
    }

    /** Durable serial queue: every URL has an independent cancel/retry/status row. */
    suspend fun launchBatch(container: AppContainer, urls: List<String>): Int =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(urls.isNotEmpty() && urls.all { com.aumakua.app.engine.LinkParser.parse(it) !is com.aumakua.app.engine.LinkParser.Parsed.Invalid ||
            com.aumakua.app.engine.ServiceLinks.parse(it) != null })
            val jobs = mutableListOf<androidx.work.OneTimeWorkRequest>()
            val ids = mutableListOf<Long>()
            try {
                for (url in urls) {
                    val payload = com.aumakua.app.engine.DownloadPayloads.save(
                        java.io.File(container.appContext.filesDir, "download_payloads"),
                        org.json.JSONObject().put("batch_url", url).toString())
                    val id = container.db.downloadDao().insert(DownloadTaskEntity(
                        title = url.substringAfter("instagram.com/"), source = url, kind = "BATCH", state = "QUEUED",
                        progress = 0, totalItems = 0, doneItems = 0, errorKey = null, errorDetail = null,
                        outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = null,
                        payload = payload, mode = DownloadWorker.MODE_FILES))
                    ids.add(id)
                    jobs.add(request(container.appContext, id, DownloadWorker.MODE_FILES, container.settings.defaultQuality, false))
                }
                // Shared chain also bounds repeated batch submissions. Workers record a per-link
                // failure and return success, so an inaccessible URL cannot cancel remaining links.
                var chain = WorkManager.getInstance(container.appContext).beginUniqueWork(
                    "batch-download-serial", ExistingWorkPolicy.APPEND_OR_REPLACE, jobs.first())
                jobs.drop(1).forEach { chain = chain.then(it) }
                chain.enqueue().result.get()
                jobs.size
            } catch (e: Exception) {
                ids.forEach { container.db.downloadDao().updateFinished(it, "FAILED", System.currentTimeMillis(), "error_generic", "Batch enqueue failed", null) }
                throw e
            }
        }

    private fun request(context: Context, taskId: Long, mode: String, quality: SettingsRepository.Quality, notify: Boolean) =
        OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 60, java.util.concurrent.TimeUnit.SECONDS)
            .setInputData(Data.Builder().putLong(DownloadWorker.KEY_TASK_ID, taskId)
                .putString(DownloadWorker.KEY_MODE, mode).putString(DownloadWorker.KEY_QUALITY, quality.name)
                .putBoolean(DownloadWorker.KEY_NOTIFY, notify).build())
            .addTag(DownloadWorker.uniqueName(taskId)).build().also {
                // A canceled queued batch node may still wake later. Only the newest retry
                // is allowed to own the task; an old node must not redownload it.
                check(context.getSharedPreferences("download_attempts", Context.MODE_PRIVATE)
                    .edit().putString(taskId.toString(), it.id.toString()).commit())
            }

    fun enqueue(
        context: Context,
        taskId: Long,
        mode: String,
        quality: SettingsRepository.Quality,
        notify: Boolean,
    ) {
        context.getSharedPreferences("download_quality", Context.MODE_PRIVATE).edit()
            .putString(taskId.toString(), quality.name).apply()
        val req = request(context, taskId, mode, quality, notify)
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                DownloadWorker.uniqueName(taskId),
                ExistingWorkPolicy.REPLACE,
                req,
            )
    }

    /** Recover a Room commit followed by process death before WorkManager enqueue. */
    suspend fun recoverUnscheduled(container: AppContainer) {
        val manager = WorkManager.getInstance(container.appContext)
        container.db.downloadDao().allTasks().filter { it.state == "QUEUED" && it.payload != null }.forEach { task ->
            val work = manager.getWorkInfosByTag(DownloadWorker.uniqueName(task.id)).get()
            if (work.none { !it.state.isFinished } && container.db.downloadDao().getById(task.id)?.state == "QUEUED") {
                enqueue(container.appContext, task.id, task.mode, savedQuality(container, task.id), true)
            }
        }
    }

    private fun savedQuality(container: AppContainer, id: Long) = runCatching {
        SettingsRepository.Quality.valueOf(container.appContext.getSharedPreferences("download_quality", Context.MODE_PRIVATE)
            .getString(id.toString(), container.settings.defaultQuality.name)!!)
    }.getOrDefault(SettingsRepository.Quality.HIGHEST)

    suspend fun pause(container: AppContainer, id: Long) {
        container.db.downloadDao().pause(id)
        WorkManager.getInstance(container.appContext).cancelUniqueWork(DownloadWorker.uniqueName(id))
    }

    suspend fun resume(container: AppContainer, id: Long) {
        val dao = container.db.downloadDao()
        val task = dao.getById(id) ?: return
        if (task.state != "PAUSED") return
        dao.resume(id)
        enqueue(container.appContext, id, task.mode, savedQuality(container, id), true)
    }

    /** Re-enqueues a failed/canceled task using its stored payload. */
    suspend fun retry(container: AppContainer, taskId: Long): Boolean {
        val task = container.db.downloadDao().getById(taskId) ?: return false
        val payload = task.payload ?: return false
        // Reset state and relaunch with the same payload.
        container.db.downloadDao().updateFinished(
            id = taskId,
            state = "QUEUED",
            now = System.currentTimeMillis(),
            errorKey = null,
            errorDetail = null,
            outputPath = null,
        )
        container.db.downloadDao().updateProgress(taskId, "QUEUED", 0, 0)
        enqueue(
            context = container.appContext,
            taskId = taskId,
            mode = task.mode,
            quality = savedQuality(container, taskId),
            notify = true,
        )
        return true
    }
}
