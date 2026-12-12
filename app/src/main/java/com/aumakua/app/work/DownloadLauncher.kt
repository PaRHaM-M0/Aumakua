package com.aumakua.app.work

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

    suspend fun launch(container: AppContainer, request: Request): Long {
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
                totalItems = request.posts.sumOf { it.items.size },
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

    fun enqueue(
        context: Context,
        taskId: Long,
        mode: String,
        quality: SettingsRepository.Quality,
        notify: Boolean,
    ) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                Data.Builder()
                    .putLong(DownloadWorker.KEY_TASK_ID, taskId)
                    // The payload is persisted in the task row; WorkManager Data is capped at 10 KB.
                    .putString(DownloadWorker.KEY_MODE, mode)
                    .putString(DownloadWorker.KEY_QUALITY, quality.name)
                    .putBoolean(DownloadWorker.KEY_NOTIFY, notify)
                    .build(),
            )
            .addTag(DownloadWorker.uniqueName(taskId))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                DownloadWorker.uniqueName(taskId),
                ExistingWorkPolicy.REPLACE,
                req,
            )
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
            quality = container.settings.defaultQuality,
            notify = true,
        )
        return true
    }
}
