package com.aumakua.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.TestListenableWorkerBuilder
import com.aumakua.app.core.SettingsRepository
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.engine.*
import com.aumakua.app.work.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipInputStream

/** Real Room + MediaStore ZIP publication; offline staged/provider fixtures, not live access proof. */
@RunWith(AndroidJUnit4::class)
class GroupedZipPublicationTest {
    @Test fun mixedOwnersAndProvidersPublishOneZipWithNoRepeatedMediaBytes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val dao = container.db.downloadDao()
        val previousMetadata = container.settings.autoMetadata
        container.settings.autoMetadata = true
        fun png(color: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            return java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); bitmap.recycle() }.toByteArray()
        }
        val firstBytes = png(android.graphics.Color.RED)
        val secondBytes = png(android.graphics.Color.BLUE)
        fun post(id: String, owner: String) = ThumbnailMedia.from(ExternalMedia(id, "Fixture", owner,
            "https://invalid.example/$id.png", emptyList(), false), "https://www.instagram.com/p/$id/")!!
            .copy(mediaId = id, ownerUsername = owner, caption = "Caption $id")
        val posts = listOf(post("zip_fixture_a", "owner_a"), post("zip_fixture_b", "owner_b"))
        val id = dao.insert(DownloadTaskEntity(title = "Mixed ZIP fixture", source = "batch-preview", kind = "ZIP",
            state = "QUEUED", progress = 0, totalItems = 3, doneItems = 0, errorKey = null, errorDetail = null,
            outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = null, payload = null, mode = "ZIP"))
        val staging = File(context.filesDir, "transfer_staging/$id/instagram").apply { mkdirs() }
        listOf(firstBytes, secondBytes).forEachIndexed { index, bytes ->
            val target = File(staging, "${index}_0.png").apply { writeBytes(bytes) }
            File(target.path + ".complete").writeText(bytes.size.toString())
        }
        var output: Uri? = null
        val external = ExternalMedia("zip_fixture_pin", "Pin", "board_owner", null, emptyList(), false, isVideo = false)
        try {
            val worker = TestListenableWorkerBuilder<DownloadWorker>(context).build()
            val sources = JSONArray().put(JSONObject().put("external_url", "https://www.pinterest.com/pin/12345/")
                .put("selected_ids", JSONArray().put(external.id)).put("choices", JSONObject()))
            InstagramTransfer.run(worker, container, id, posts, "ZIP", SettingsRepository.Quality.HIGHEST, { true }, sources,
                externalMetadata = { link -> assertEquals(ServiceLinks.Service.PINTEREST, link.service); listOf(external) },
                externalDownload = { _, _, _, directory, progress ->
                    progress(1f)
                    File(directory, "media.png").apply { writeBytes(firstBytes) }
                })
            val task = dao.getById(id)!!
            assertEquals("DONE", task.state)
            output = Uri.parse(requireNotNull(task.outputPath))
            val outputFolder = context.contentResolver.query(output!!,
                arrayOf(android.provider.MediaStore.Downloads.RELATIVE_PATH), null, null, null)?.use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getString(0)
            }
            assertEquals("Download/Aumakua/owner_a/batch/", outputFolder)
            val entries = linkedMapOf<String, ByteArray>()
            context.contentResolver.openInputStream(output!!)!!.use { input -> ZipInputStream(input).use { zip ->
                while (true) { val entry = zip.nextEntry ?: break; assertFalse(entries.containsKey(entry.name)); entries[entry.name] = zip.readBytes() }
            } }
            assertEquals("Duplicate image bytes must appear once", 2, entries.keys.count { it.endsWith(".png") })
            val manifest = JSONObject(entries.values.zip(entries.keys).first { it.second.endsWith("manifest.json") }.first.toString(Charsets.UTF_8))
            assertEquals(3, manifest.getJSONArray("posts").length())
            val archived = (posts.map { it.mediaId!! } + "PINTEREST:${external.id}").map {
                requireNotNull(container.db.archiveDao().getById(it))
            }
            assertTrue(archived.all { JSONArray(it.localPaths).let { a -> a.length() == 1 && a.getString(0) == output.toString() } })
        } finally {
            container.settings.autoMetadata = previousMetadata
            output?.let(container.downloader::discard)
            (posts.map { it.mediaId!! } + "PINTEREST:${external.id}").forEach { container.db.archiveDao().deleteById(it) }
            dao.getById(id)?.let { dao.delete(it) }
            staging.parentFile?.deleteRecursively()
        }
    }
}
