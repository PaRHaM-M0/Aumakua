package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.work.DownloadWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** A real Room/WorkManager worker must retain staging and wait, not report false completion. */
@RunWith(AndroidJUnit4::class)
class DownloadCooldownTest {
    @Test fun serverWaitQueuesInstagramWorkWithoutTouchingItsStagedFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val settings = container.settings
        val oldDeadline = settings.instagramGuestRetryAfterAt
        val oldMode = settings.publicAccountUserId
        val dao = container.db.downloadDao()
        // Empty posts would fail NotFound if the cooldown guard were not used.
        val id = dao.insert(DownloadTaskEntity(title = "Offline cooldown fixture", source = "fixture", kind = "ZIP",
            state = "QUEUED", progress = 30, totalItems = 1, doneItems = 0, errorKey = null, errorDetail = null,
            outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = null, payload = null, mode = "ZIP"))
        val staging = File(context.filesDir, "transfer_staging/$id").apply { mkdirs() }
        val partial = File(staging, "keep.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            settings.publicAccountUserId = null
            settings.instagramGuestRetryAfterAt = System.currentTimeMillis() + 120_000
            val worker = TestListenableWorkerBuilder<DownloadWorker>(context.applicationContext).setInputData(
                Data.Builder().putLong(DownloadWorker.KEY_TASK_ID, id).putString(DownloadWorker.KEY_POSTS, "[]").build()).build()
            assertEquals(ListenableWorker.Result.retry(), worker.doWork())
            val task = dao.getById(id)!!
            assertEquals("QUEUED", task.state)
            assertEquals(30, task.progress)
            assertNull(task.outputPath)
            assertArrayEquals(byteArrayOf(1, 2, 3), partial.readBytes())
        } finally {
            settings.instagramGuestRetryAfterAt = oldDeadline
            settings.publicAccountUserId = oldMode
            dao.getById(id)?.let { dao.delete(it) }
            staging.deleteRecursively()
        }
    }
}
