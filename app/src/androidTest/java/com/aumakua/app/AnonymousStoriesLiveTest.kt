package com.aumakua.app

import android.media.MediaExtractor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.StoryNavigation
import com.aumakua.app.engine.AnonymousStories
import com.aumakua.app.engine.Http
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opt-in real public service/media transfer on Android, NOT a synthetic fixture.
 * Never needs a user's account. Public username is the supplied realrudyreyes.
 * The account can have no active stories; that is inconclusive and fails this live gate.
 */
@RunWith(AndroidJUnit4::class)
class AnonymousStoriesLiveTest {
    @Test fun anonymousPublicStoryContainsDecodableVideoBytes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveAnonymous") == "true")
        val container = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AumakuaApp).container
        assertFalse(container.session.isLoggedIn())
        // Test the actual default profile-story route, not the retired Socket.IO helper.
        val items = container.sessionApi.activeStories("realrudyreyes")
        assertTrue("No active original video available: live download acceptance inconclusive", items.any { it.isVideo })
        val story = items.first { it.isVideo }
        val url = story.videoUrl!!
        assertVideoTransfer(url)
    }

    @Test fun publicExactStoryLinkTransfersVideo() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveAnonymous") == "true")
        val container = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AumakuaApp).container
        val story = container.sessionApi.exactStory("realrudyreyes", "4051471733541466264")
        assertEquals("4051471733541466264", story.mediaId)
        assertVideoTransfer(story.videoUrl!!)
    }

    @Test fun publicHighlightTrayOpensCollectionAndTransfersVideo() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveAnonymous") == "true")
        val provider = StoryNavigation()
        val highlights = provider.highlights("realrudyreyes")
        assertTrue("No public highlights returned", highlights.isNotEmpty())
        val items = provider.highlightForUser("realrudyreyes", highlights.first().id)
        assertTrue("No public highlight video returned", items.any { it.isVideo })
        assertEquals(items.size, items.distinctBy { it.mediaId }.size)
        assertTrue("Collection thumbnails missing", items.all { it.imageUrl != null })
        assertVideoTransfer(items.first { it.isVideo }.videoUrl!!)
    }

    private fun assertVideoTransfer(url: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("public-story-", ".mp4", context.cacheDir)
        try {
            val client = Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build()
            val request = okhttp3.Request.Builder().url(url).header("User-Agent", Http.WEB_USER_AGENT)
                .header("Referer", AnonymousStories.referer(url)).build()
            assertNull(request.header("Cookie"))
            client.newCall(request).execute().use { response ->
                assertTrue("Public media HTTP ${response.code}", response.isSuccessful)
                assertTrue(response.header("Content-Type").orEmpty().startsWith("video/"))
                val source = response.body!!.source()
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                file.outputStream().use { output ->
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        assertTrue("Live test bounded at 30MB", total <= 30_000_000)
                        output.write(buffer, 0, count)
                    }
                }
                assertTrue(total > 0)
            }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                assertTrue("No playable video track", (0 until extractor.trackCount).any { index ->
                    val format = extractor.getTrackFormat(index)
                    format.getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("video/") &&
                        format.getInteger(android.media.MediaFormat.KEY_WIDTH) > 0 &&
                        format.getInteger(android.media.MediaFormat.KEY_HEIGHT) > 0
                })
            } finally { extractor.release() }
        } finally { file.delete() }
    }
}
