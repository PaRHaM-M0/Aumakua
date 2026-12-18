package com.aumakua.app

import androidx.room.Room
import androidx.room.withTransaction
import com.aumakua.app.data.db.ArchiveEntity
import kotlinx.coroutines.CancellationException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.db.AppDatabase
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.work.TransferMeter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadStateTest {
    @Test fun losingPublicationCasRollsBackArchiveWithoutErasingPreviousDownload() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.downloadDao()
            val id = dao.insert(DownloadTaskEntity(title = "offline", source = "offline", kind = "SINGLE",
                state = "PAUSED", progress = 90, totalItems = 1, doneItems = 1, errorKey = null,
                errorDetail = null, outputPath = null, createdAt = 1, finishedAt = null, payload = null, mode = "FILES"))
            val original = ArchiveEntity("post", null, "https://example.com/post", "POST", null, null,
                1, "owner", "https://example.com", null, null, null, null, "[]", "[]", 1, null, "[old]")
            db.archiveDao().upsert(original)
            try {
                db.withTransaction {
                    db.archiveDao().upsert(original.copy(localPaths = "[discarded]"))
                    if (dao.finishActive(id, "DONE", 10, null, null, "discarded") != 1)
                        throw CancellationException("Pause won")
                }
                fail("Paused task must not publish")
            } catch (_: CancellationException) { }
            assertEquals("[old]", db.archiveDao().getAll().single().localPaths)
            assertEquals("PAUSED", dao.getById(id)!!.state)
        } finally { db.close() }
    }

    @Test fun pauseCannotBeOverwrittenByLateProgressAndResumeRetainsPosition() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.downloadDao()
            val id = dao.insert(DownloadTaskEntity(title = "offline", source = "offline", kind = "GROUP",
                state = "RUNNING", progress = 50, totalItems = 2, doneItems = 1, errorKey = null,
                errorDetail = null, outputPath = null, createdAt = 1, finishedAt = null, payload = null, mode = "FILES"))
            var clock = 0L
            val meter = TransferMeter(dao, id) { clock }
            meter.sample(0, 1000, 0.0)
            clock = 1000
            meter.sample(500, 1000, 0.5)
            assertEquals(500L, dao.getById(id)!!.bytesPerSecond)
            assertEquals(1L, dao.getById(id)!!.etaSeconds)
            dao.addActiveTime(id, 1000)
            assertEquals(1000L, dao.getById(id)!!.activeMillis)
            assertEquals(500L, dao.getById(id)!!.averageBytesPerSecond)
            dao.pause(id)
            dao.updateProgress(id, "RUNNING", 99, 2)
            dao.telemetry(id, 9999, 1, 9999, 10000)
            assertEquals(0, dao.finishActive(id, "DONE", 10, null, null, "invalid"))
            dao.addActiveTime(id, 1000)
            assertEquals(2000L, dao.getById(id)!!.activeMillis)
            val paused = dao.getById(id)!!
            assertEquals("PAUSED", paused.state)
            assertEquals(50, paused.progress)
            assertEquals(1, paused.doneItems)
            assertEquals(0L, paused.bytesPerSecond)
            dao.resume(id)
            assertEquals("QUEUED", dao.getById(id)!!.state)
            assertEquals(50, dao.getById(id)!!.progress)
            dao.updateProgress(id, "RUNNING", 50, 1)
            assertEquals(1, dao.finishActive(id, "DONE", 10, null, null, "offline-result"))
        } finally { db.close() }
    }
}
