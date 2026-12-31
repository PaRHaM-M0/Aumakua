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

/** Durable discovery followed by one ZIP, or explicit independent-file opt-out.
 * The scan is complete only after a real terminal cursor, never after an arbitrary page cap. */
object ProfileArchiveTransfer {
    suspend fun run(worker: CoroutineWorker, container: AppContainer, taskId: Long, username: String,
                    quality: SettingsRepository.Quality, currentAttempt: () -> Boolean, zip: Boolean = true) {
        val dao = container.db.downloadDao()
        val task = dao.getById(taskId) ?: return
        val nid = (taskId % 1_000_000).toInt() + 1_000_000
        fun scanNotification(found: Int) = NotificationHelper.progressNotification(container.appContext,
            nid, task.title, container.appContext.getString(R.string.profile_archive_scanning, username, found), null)
        worker.setForeground(ForegroundInfo(nid, scanNotification(0),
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
            // Report discovered-item count, not a fabricated byte-transfer percentage.
            dao.updateProgress(taskId, "RUNNING", 0, posts.size)
            runCatching { androidx.core.app.NotificationManagerCompat.from(container.appContext)
                .notify(nid, scanNotification(posts.size)) }
        }
        com.aumakua.app.engine.ProfileArchiveParts.validateCount(profile.mediaCount, posts.size)
        if (posts.isEmpty()) throw AppError.NotFound
        // One complete profile request is one ZIP, never silently split into parts.
        check()
        if (zip) InstagramTransfer.run(worker, container, taskId, posts, DownloadWorker.MODE_ZIP, quality, currentAttempt)
        else {
            var units = DownloadLauncher.isolateFiles(container, taskId, posts, quality, true)
            units = units.map { if (it.items.isEmpty()) container.sessionApi.resolveBrowserPost(it) else it }
            units = DownloadLauncher.isolateFiles(container, taskId, units, quality, true)
            InstagramTransfer.run(worker, container, taskId, units, DownloadWorker.MODE_FILES, quality, currentAttempt)
        }
    }
}
