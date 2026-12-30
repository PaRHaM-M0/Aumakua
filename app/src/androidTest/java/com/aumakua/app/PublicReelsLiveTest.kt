package com.aumakua.app

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private fun reelsGuestRefusal(error: com.aumakua.app.core.AppError): String? = when (error) {
    com.aumakua.app.core.AppError.RateLimited -> "upstream-rate-limit"
    is com.aumakua.app.core.AppError.ExternalAccessBlocked -> when (error.stage) {
        "public-feed-http-401", "guest-bootstrap-endpoint-cooldown" -> error.stage
        else -> null
    }
    is com.aumakua.app.core.AppError.PublicAccessBlocked -> when (error.stage) {
        "public-feed-http-401", "guest-bootstrap-endpoint-cooldown" -> error.stage
        else -> null
    }
    else -> null
}

/** Real, anonymous Reels connection check; does not substitute a filtered Posts page. */
@RunWith(AndroidJUnit4::class)
class PublicReelsLiveTest {
    @Test fun publicReelsUseIndependentConnectionAndReturnDecodableCover() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveProfilePosts") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse("Guest Reels gate must not borrow an attached account", container.session.isLoggedIn())
        try {
        val profile = container.sessionApi.profileByUsername("instagram")
        assertTrue(profile.privacyKnown && !profile.isPrivate)
        val page = container.sessionApi.profilePostsPage(profile, reels = true)
        assertTrue("Anonymous Reels connection returned no real media", page.posts.isNotEmpty())
        assertTrue(page.posts.all { it.type == PostType.REEL && !it.shortcode.isNullOrBlank() })
        val post = page.posts.first()
        val candidates = (listOfNotNull(post.thumbUrl) + post.previewUrls).distinct().take(3)
        assertTrue("Reel cover candidates missing", candidates.isNotEmpty())
        val file = File.createTempFile("public-reel-cover-", ".img", context.cacheDir)
        try {
            var decoded = false
            for (url in candidates) {
                try {
                    ResumableFile.download(Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build(),
                        url, file, headers = mapOf("User-Agent" to Http.WEB_USER_AGENT,
                            "Referer" to "https://www.instagram.com/"),
                        acceptContentType = { it?.startsWith("image/") == true },
                        progress = { bytes, _ -> assertTrue(bytes <= 20_000_000) })
                    BitmapFactory.decodeFile(file.path)?.let { bitmap ->
                        decoded = bitmap.width > 0 && bitmap.height > 0
                        bitmap.recycle()
                    }
                    if (decoded) break
                } catch (e: com.aumakua.app.core.AppError) {
                    if (reelsGuestRefusal(e) != null) throw e
                }
                catch (_: java.io.IOException) { }
                finally { file.delete() }
            }
            assertTrue("Real anonymous Reels cover did not transfer and decode", decoded)
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Instagram public Reels: reels=${page.posts.size} cover_transferred_decoded=true")
            })
        } finally { file.delete() }
        } catch (e: com.aumakua.app.core.AppError) {
            val reason = reelsGuestRefusal(e) ?: throw e
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Instagram public Reels unavailable: reason=$reason; no Reel/cover success claimed")
            })
            return
        }
    }
}
