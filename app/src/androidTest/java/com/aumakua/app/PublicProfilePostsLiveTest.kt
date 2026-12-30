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

private fun instagramGuestRefusal(error: com.aumakua.app.core.AppError): String? = when (error) {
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

/** Live guest gate: real app API, posts and transferred/decoded covers when available.
 * A rate limit is explicitly reported as unavailable, never empty-list or download success.
 * This proves access only for these public samples, never signed-in account access.
 */
@RunWith(AndroidJUnit4::class)
class PublicProfilePostsLiveTest {
    @Test fun appleSearchReturnsAnActualAccount() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveProfilePosts") == "true")
        val users = try { PublicInstagramClient().searchUsers("apple") }
        catch (e: com.aumakua.app.core.AppError) {
            val reason = instagramGuestRefusal(e) ?: throw e
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Instagram guest search unavailable: reason=$reason; no account/post result claimed")
            })
            return
        }
        assertTrue("code=live-search-apple-missing", users.any { it.username.equals("apple", true) })
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
            putString("stream", "Instagram guest search: account=apple found=true")
        })
    }

    @Test fun realPublicProfilesReturnPostsAndEverySampledCoverDecodes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveProfilePosts") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse("Guest gate must not borrow an attached account", container.session.isLoggedIn())
        val api = container.sessionApi
        var decoded = 0
        var profilesCompleted = 0
        try {
        for (username in listOf("nasa", "natgeo", "instagram")) {
            val profile = api.profileByUsername(username)
            assertTrue("code=live-profile-identity", profile.id.isNotBlank() && profile.privacyKnown && !profile.isPrivate)
            val page = api.profilePostsPage(profile)
            assertTrue("code=live-profile-posts-empty", page.posts.size >= 3)
            for (post in page.posts.take(6)) {
                val candidates = (listOfNotNull(post.thumbUrl) + post.previewUrls).distinct()
                assertTrue("code=live-profile-cover-missing", candidates.isNotEmpty())
                val file = File.createTempFile("profile-cover-", ".img", context.cacheDir)
                try {
                    var loaded = false
                    for (url in candidates.take(3)) {
                        try {
                            ResumableFile.download(Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build(), url, file,
                                headers = mapOf("User-Agent" to Http.WEB_USER_AGENT, "Referer" to AnonymousStories.referer(url)),
                                acceptContentType = { it?.startsWith("image/") == true }, progress = { bytes, _ -> assertTrue(bytes <= 20_000_000) })
                            val image = BitmapFactory.decodeFile(file.path)
                            if (image != null) {
                                assertTrue(image.width > 0 && image.height > 0)
                                image.recycle(); loaded = true; decoded++; break
                            }
                        } catch (e: com.aumakua.app.core.AppError.RateLimited) { throw e }
                        catch (_: java.io.IOException) { }
                        finally { file.delete() }
                    }
                    assertTrue("code=live-profile-cover-decode", loaded)
                } finally { file.delete() }
            }
            Thread.sleep(3000)
            profilesCompleted++
        }
        } catch (e: com.aumakua.app.core.AppError) {
            val reason = instagramGuestRefusal(e) ?: throw e
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Instagram guest posts/covers unavailable: reason=$reason; completed_profiles=$profilesCompleted; decoded_covers=$decoded; feed_not_claimed_complete")
            })
            return
        }
        assertTrue("code=live-profile-cover-sample-too-small", decoded >= 9)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
            putString("stream", "Instagram guest posts/covers: profiles=$profilesCompleted decoded_covers=$decoded; real transfer and decode passed")
        })
    }
}
