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
