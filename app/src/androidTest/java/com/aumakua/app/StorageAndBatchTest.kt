package com.aumakua.app

import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.aumakua.app.engine.DownloadPayloads
import com.aumakua.app.work.DownloadLauncher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Offline persistence tests only, not 200 live network downloads. */
@RunWith(AndroidJUnit4::class)
class StorageAndBatchTest {
    @Test fun ownerMediaStorePathIsRealNotJustAFileName() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val (uri, out) = container.downloader.openOutput("aumakua-path-test.txt", "text/plain", "Sample.Name")
        try {
            out.use { it.write("offline fixture".toByteArray()) }
            container.downloader.commit(uri)
            context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.RELATIVE_PATH), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals("Download/Aumakua/sample.name/", it.getString(0))
            }
        } finally { container.downloader.discard(uri) }
    }

    @Test fun pageMediaStorePathIsNestedBelowItsSafeOwnerFolder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val (uri, out) = container.downloader.openOutput("page-id-fixture.jpg", "image/jpeg", "Sample.Name", "ABC123")
        try {
            out.use { it.write(byteArrayOf(1, 2, 3)) }
            container.downloader.commit(uri)
            context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.RELATIVE_PATH), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals("Download/Aumakua/sample.name/ABC123/", it.getString(0))
            }
        } finally { container.downloader.discard(uri) }
    }

    @Test fun sweepRemovesCompletedPrivateCopyButPreservesPausedTransferAndSharedOutput() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val dao = container.db.downloadDao()
        fun task(state: String) = com.aumakua.app.data.db.DownloadTaskEntity(title = "Storage fixture", source = "offline",
            kind = "SINGLE", state = state, progress = 100, totalItems = 1, doneItems = 1,
            errorKey = null, errorDetail = null, outputPath = null, createdAt = 1, finishedAt = 1,
            payload = null, mode = "FILES")
        val done = dao.insert(task("DONE"))
        val paused = dao.insert(task("PAUSED"))
        val completeDir = File(context.filesDir, "transfer_staging/$done").apply { mkdirs() }
        val pausedDir = File(context.filesDir, "transfer_staging/$paused").apply { mkdirs() }
        File(completeDir, "media.mp4").writeBytes(ByteArray(1024))
        File(pausedDir, "media.mp4.part").writeBytes(ByteArray(1024))
        val (uri, out) = container.downloader.openOutput("aumakua-storage-fixture.txt", "text/plain", "offline")
        try {
            out.use { it.write("saved output".toByteArray()) }; container.downloader.commit(uri)
            com.aumakua.app.work.StorageMaintenance.sweep(container, manual = true)
            assertFalse(completeDir.exists())
            assertTrue(File(pausedDir, "media.mp4.part").exists())
            context.contentResolver.openInputStream(uri)!!.use { assertEquals("saved output", it.bufferedReader().readText()) }
        } finally {
            container.downloader.discard(uri)
            completeDir.deleteRecursively(); pausedDir.deleteRecursively()
            dao.getById(done)?.let { dao.delete(it) }; dao.getById(paused)?.let { dao.delete(it) }
        }
    }

    @Test fun independentCarouselArchiveWritesPreserveEverySavedPath() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val base = com.aumakua.app.engine.ThumbnailMedia.from(com.aumakua.app.engine.ExternalMedia(
            "archive-split-fixture", "Offline", "fixture", "https://invalid.example/image.jpg", emptyList(), false),
            "https://www.instagram.com/p/ArchiveSplitFixture/")!!.copy(mediaId = "archive-split-fixture")
        val post = base.copy(items = (1..3).map { base.items.single().copy(index = it) })
        try {
            com.aumakua.app.engine.DownloadUnits.posts(listOf(post)).forEachIndexed { index, unit ->
                container.archiveRepo.archivePost(unit, listOf("content://fixture/$index"), true)
            }
            val saved = requireNotNull(container.db.archiveDao().getById("archive-split-fixture"))
            assertEquals(3, saved.itemCount)
            assertEquals(3, org.json.JSONArray(saved.localPaths).length())
        } finally {
            container.db.archiveDao().getById("archive-split-fixture")?.let { container.db.archiveDao().deleteById(it.id) }
        }
    }

    @Test fun selectedProfileSummaryCreatesVisibleDownloadManagerTaskWithItsMediaCount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val previousPublic = container.settings.publicRetryAfterAt
        val previousGuest = container.settings.instagramGuestRetryAfterAt
        val holdOff = System.currentTimeMillis() + 3_600_000L
        container.settings.publicRetryAfterAt = holdOff
        container.settings.instagramGuestRetryAfterAt = holdOff
        val tile = requireNotNull(com.aumakua.app.engine.ThumbnailMedia.from(
            com.aumakua.app.engine.ExternalMedia("shared-summary", "Shared", "fixture",
                "https://cdn.example/summary.jpg", emptyList(), false),
            "https://www.instagram.com/p/SharedSummary/"))
        val summary = tile.copy(shortcode = "SharedSummary", items = emptyList(), sourceItemCount = 3,
            collaborators = listOf("sample"), ownerUsername = "sample")
        var taskId: Long? = null
        try {
            taskId = DownloadLauncher.launch(container, DownloadLauncher.Request(
                posts = listOf(summary), title = "sample", source = "https://www.instagram.com/sample/",
                kind = "ZIP", mode = com.aumakua.app.work.DownloadWorker.MODE_ZIP,
                quality = container.settings.defaultQuality, notify = true))
            val task = requireNotNull(container.downloadsRepo.get(taskId!!))
            assertTrue("The Download Manager row must remain visible while queued/running", task.state in setOf("QUEUED", "RUNNING"))
            assertEquals(3, task.totalItems)
            val payload = DownloadPayloads.read(File(context.filesDir, "download_payloads"), requireNotNull(task.payload))
            val restored = org.json.JSONArray(payload).getJSONObject(0)
            assertEquals("SharedSummary", restored.getString("shortcode"))
            assertEquals(3, restored.getInt("sourceItemCount"))
            assertEquals("sample", restored.getJSONArray("collaborators").getString(0))
            assertTrue(WorkManager.getInstance(context).getWorkInfosByTag(
                com.aumakua.app.work.DownloadWorker.uniqueName(task.id)).get().isNotEmpty())
        } finally {
            taskId?.let { id ->
                WorkManager.getInstance(context).cancelUniqueWork(com.aumakua.app.work.DownloadWorker.uniqueName(id)).result.get()
                container.db.downloadDao().getById(id)?.let { task ->
                    com.aumakua.app.engine.DownloadPayloads.delete(File(context.filesDir, "download_payloads"), task.payload)
                    container.db.downloadDao().delete(task)
                }
            }
            container.settings.publicRetryAfterAt = previousPublic
            container.settings.instagramGuestRetryAfterAt = previousGuest
        }
    }

    @Test fun twoHundredUrlsAreDurablyQueuedOutsideWorkManagerData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val previous = container.settings.publicRetryAfterAt
        // Prevent the first worker doing any network work during this persistence test.
        container.settings.publicRetryAfterAt = System.currentTimeMillis() + 3_600_000L
        val urls = (1..200).map { "https://www.instagram.com/p/OfflineBatch$it/" }
        try {
            assertEquals(200, DownloadLauncher.launchBatch(container, urls))
            val tasks = container.db.downloadDao().observe("").first().filter { it.source in urls }
            assertEquals(200, tasks.size)
            tasks.forEach { task ->
                val payload = requireNotNull(task.payload)
                assertTrue(payload.startsWith("aumakua-payload-v1:"))
                val saved = DownloadPayloads.read(File(context.filesDir, "download_payloads"), payload)
                assertEquals(task.source, JSONObject(saved).getString("batch_url"))
            }
            val jobs = WorkManager.getInstance(context).getWorkInfosForUniqueWork("batch-download-serial").get()
            assertEquals(200, jobs.size)
        } finally {
            WorkManager.getInstance(context).cancelUniqueWork("batch-download-serial").result.get()
            container.db.downloadDao().observe("").first().filter { it.source in urls }.forEach {
                container.downloadsRepo.cancel(it.id)
            }
            container.db.downloadDao().clearFinished()
            container.settings.publicRetryAfterAt = previous
        }
    }
}
