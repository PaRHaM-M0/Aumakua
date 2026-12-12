package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.engine.ExternalEngine
import com.aumakua.app.engine.ServiceLinks
import com.aumakua.app.work.ExternalTransfer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Explicit opt-in live probes of the user's public examples; no Instagram session or secrets. */
@RunWith(AndroidJUnit4::class)
class LiveExternalSamplesTest {
    private fun probe(url: String, minimum: Int) = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "live-external-sample").apply { deleteRecursively(); mkdirs() }
        try {
            withTimeout(300_000L) {
                val link = ServiceLinks.parse(url)!!
                val media = ExternalEngine.metadata(context, link)
                assertTrue("No extracted media", media.isNotEmpty())
                val item = media.first()
                val edge = if (item.isVideo) item.resolutions(minimum).firstOrNull() else null
                if (item.isVideo) assertNotNull("No requested resolution returned", edge)
                val file = ExternalEngine.download(context, link, item, edge, directory) { }
                assertTrue("Missing downloaded output", file.isFile && file.length() > 0)
                if (item.isVideo) ExternalTransfer.validateTracks(file,
                    requireAudio = item.hasAudio || link.service == ServiceLinks.Service.YOUTUBE)
            }
        } catch (e: AppError) {
            // Keep upstream stderr, cookies, signed URLs and other details out of CI logs.
            throw AssertionError("Live sample failed: ${e.messageKey}; code=${(e as? AppError.ExternalAccessBlocked)?.stage ?: "service-refusal"}")
        } finally { directory.deleteRecursively() }
    }

    @Test fun pinterestPublicSample() = probe("https://pin.it/3ri58b3kj", 1)
    @Test fun youtubePublicSampleWithAudio() = probe("https://youtu.be/8vpN5ILAK0Q?is=pPm68KEjfdng4ev0", 360)
    @Test fun pinterestFullAndShortBoardResolveSameCollection() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val full = ExternalEngine.metadata(context, ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!)
        val short = ExternalEngine.metadata(context, ServiceLinks.parse("https://pin.it/3SS11K4sJ")!!)
        assertTrue(full.isNotEmpty())
        assertNotNull(full.first().collectionId)
        assertEquals(full.first().collectionId, short.first().collectionId)
        assertEquals(full.map { it.id }, short.map { it.id })
    }
}
