package com.aumakua.app.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aumakua.app.AumakuaApp
import com.aumakua.app.di.AppContainer
import java.io.File

/** Only app-owned, task-scoped staging is swept. Never traverses shared Downloads or
 * deletes the native runtime, credentials, a paused transfer or archive metadata. */
object StorageMaintenance {
    data class Usage(val runtime: Long, val transfers: Long, val cache: Long, val records: Long)
    fun bytes(file: File): Long = if (!file.exists()) 0 else file.walkTopDown()
        .filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }.sumOf { it.length() }

    fun usage(context: Context): Usage = Usage(
        runtime = bytes(File(context.noBackupFilesDir, "youtubedl-android")),
        transfers = bytes(File(context.filesDir, "transfer_staging")),
        cache = bytes(context.cacheDir),
        records = bytes(File(context.applicationInfo.dataDir, "databases")) +
            bytes(File(context.applicationInfo.dataDir, "shared_prefs")) + bytes(File(context.filesDir, "download_payloads")),
    )

    suspend fun sweep(container: AppContainer, manual: Boolean = false) {
        val root = File(container.appContext.filesDir, "transfer_staging")
        root.listFiles().orEmpty().forEach { directory ->
            val id = directory.name.toLongOrNull() ?: return@forEach
            DownloadWorker.cleanUnused(container, id, manual)
        }
        val tasks = container.db.downloadDao().allTasks()
        val payloadDirectory = File(container.appContext.filesDir, "download_payloads")
        tasks.filter { it.state == "DONE" }.forEach { com.aumakua.app.engine.DownloadPayloads.delete(payloadDirectory, it.payload) }
        val liveReferences = tasks.mapNotNull { com.aumakua.app.engine.DownloadPayloads.referenceName(it.payload) }.toSet()
        payloadDirectory.listFiles().orEmpty().filter {
            it.name !in liveReferences && System.currentTimeMillis() - it.lastModified() >= com.aumakua.app.engine.StoragePolicy.RETENTION_MS
        }.forEach { it.delete() }
    }
}

class StorageCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        StorageMaintenance.sweep((applicationContext as AumakuaApp).container)
        return Result.success()
    }
}
