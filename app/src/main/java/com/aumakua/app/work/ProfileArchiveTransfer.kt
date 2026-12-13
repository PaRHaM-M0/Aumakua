package com.aumakua.app.work

import android.content.pm.ServiceInfo
import android.util.AtomicFile
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.di.AppContainer
import com.aumakua.app.engine.PostInfo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Durable discovery job; the resulting ZIP parts are independent visible download jobs.
 * The scan is complete only after a real terminal cursor, never after an arbitrary page cap. */
object ProfileArchiveTransfer {
    suspend fun run(worker: CoroutineWorker, container: AppContainer, taskId: Long, username: String,
                    quality: SettingsRepository.Quality, currentAttempt: () -> Boolean) {
        val dao = container.db.downloadDao()
        val task = dao.getById(taskId) ?: return
        val nid = (taskId % 1_000_000).toInt() + 1_000_000
        worker.setForeground(ForegroundInfo(nid, NotificationHelper.progressNotification(container.appContext,
            nid, task.title, container.appContext.getString(R.string.status_running), 0),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        val directory = File(container.appContext.filesDir, "transfer_staging/$taskId").apply { mkdirs() }
        val checkpoint = AtomicFile(File(directory, "profile-scan.json"))
        var state = if (checkpoint.baseFile.exists() || File(checkpoint.baseFile.path + ".bak").exists())
            JSONObject(checkpoint.openRead().bufferedReader().use { it.readText() }) else JSONObject()
        val profile = container.sessionApi.profileByUsername(username)
        if (state.has("owner") && state.getString("owner") != profile.id)
            throw AppError.PublicAccessBlocked("profile-archive-identity-changed")
        val posts = state.optJSONArray("posts")?.let { array ->
            (0 until array.length()).map { PostInfo.fromJson(array.getJSONObject(it)) }.toMutableList()
        } ?: mutableListOf()
        val seen = posts.map { it.mediaId ?: it.permalink }.toMutableSet()
        val cursors = state.optJSONArray("cursors")?.let { array ->
            (0 until array.length()).map { array.getString(it) }.toMutableSet()
        } ?: mutableSetOf()
        var cursor = state.optString("cursor").takeIf { it.isNotBlank() && it != "null" }
        var complete = state.optBoolean("complete")
        var emptyPages = state.optInt("emptyPages")
        fun save() {
            state = JSONObject().put("owner", profile.id).put("cursor", cursor ?: JSONObject.NULL)
                .put("complete", complete).put("emptyPages", emptyPages).put("posts", JSONArray(posts.map { it.toJson() }))
                .put("cursors", JSONArray(cursors.toList()))
            val stream = checkpoint.startWrite()
            try { stream.write(state.toString().toByteArray(Charsets.UTF_8)); checkpoint.finishWrite(stream) }
            catch (t: Throwable) { checkpoint.failWrite(stream); throw t }
        }
        suspend fun check() {
            currentCoroutineContext().ensureActive()
            if (worker.isStopped || !currentAttempt()) throw kotlinx.coroutines.CancellationException()
        }
        while (!complete) {
            check()
            val page = container.sessionApi.profilePostsPage(profile, cursor)
            val added = page.posts.filter { seen.add(it.mediaId ?: it.permalink) }
            emptyPages = com.aumakua.app.engine.ProfileArchiveParts.advance(page.nextCursor, added.size, cursors, emptyPages)
            posts += added
            cursor = page.nextCursor
            complete = cursor == null
            save()
            // Discovery count, not a fabricated byte-transfer percentage.
            dao.updateProgress(taskId, "RUNNING", 0, posts.size)
        }
        com.aumakua.app.engine.ProfileArchiveParts.validateCount(profile.mediaCount, posts.size)
        if (posts.isEmpty()) throw AppError.NotFound
        for ((index, part) in com.aumakua.app.engine.ProfileArchiveParts.split(posts).withIndex()) {
            check()
            val source = "https://www.instagram.com/$username/#archive=$taskId:${index + 1}"
            // Recover insert-before-enqueue process death without creating another ZIP task.
            val existing = dao.allTasks().firstOrNull { it.source == source }
            if (existing == null) {
                DownloadLauncher.launch(container, DownloadLauncher.Request(part,
                    "${username}_${index + 1}", source, "ZIP", DownloadWorker.MODE_ZIP, quality, true))
            } else if (existing.state == "QUEUED") {
                DownloadLauncher.enqueue(container.appContext, existing.id, existing.mode, quality, true)
            }
        }
        dao.updateTotal(taskId, posts.size)
        dao.updateProgress(taskId, "RUNNING", 100, posts.size)
        dao.finishActive(taskId, "DONE", System.currentTimeMillis(), null, null, null)
    }
}
