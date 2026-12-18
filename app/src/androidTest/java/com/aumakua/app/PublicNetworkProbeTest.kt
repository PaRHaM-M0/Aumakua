package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit opt-in real request test. Skipped in offline PR checks, never reported as live success.
 * Uses a public service account, no user's credentials, cookies or private account data. */
@RunWith(AndroidJUnit4::class)
class PublicNetworkProbeTest {
    @Test fun anonymousEnrichedAvatarDownloadsActualServedRendition() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePublic") == "true")
        val client = PublicInstagramClient()
        val profile = client.enrichedProfile(client.profileMetadata("instagram"))
        assertNotNull("An enriched total must come from metadata, not loaded-page length", profile.mediaCount)
        Http.get(profile.avatarUrl!!, mapOf("User-Agent" to Http.WEB_USER_AGENT)).use { response ->
            assertTrue(response.isSuccessful)
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeStream(response.body!!.byteStream(), null, options)
            assertTrue("Real served avatar is only ${options.outWidth}x${options.outHeight}",
                options.outWidth > 0 && options.outHeight > 0)
            android.util.Log.i("AumakuaGuestProbe", "enriched-avatar-dimensions=${options.outWidth}x${options.outHeight}")
        }
    }

    @Test fun anonymousHighlightsAndStoryContractsUseNoAccountSession() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePublic") == "true")
        val client = PublicInstagramClient()
        val profile = client.profileMetadata("instagram")
        assertFalse(profile.isPrivate)
        assertTrue("Expected persistent public highlights on the reference profile",
            client.highlightTray(profile.id).getJSONArray("tray").length() > 0)
        // A real null reel is permitted: this probe cannot promise an active story at test time.
        assertTrue(client.storyReels(profile.id).has("reel"))
    }

    @Test fun anonymousCorvetteProfileMetadataAndServedAvatar() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePublic") == "true")
        val profile = PublicInstagramClient().profileMetadata("corvette")
        assertEquals("corvette", profile.username)
        assertTrue(profile.privacyKnown)
        assertFalse(profile.isPrivate)
        assertNotNull(profile.followerCount)
        assertNotNull(profile.mediaCount)
        assertNotNull(profile.followingCount)
        assertNotNull(profile.avatarUrl)
        Http.get(profile.avatarUrl!!, mapOf("User-Agent" to Http.WEB_USER_AGENT)).use { response ->
            assertTrue(response.isSuccessful)
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeStream(response.body!!.byteStream(), null, options)
            assertTrue(options.outWidth > 0 && options.outHeight > 0)
            android.util.Log.i("AumakuaGuestProbe", "served-avatar-dimensions=${options.outWidth}x${options.outHeight}")
        }
    }

    @Test fun anonymousProfileFeedAndMediaRoundTrip() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePublic") == "true")
        val client = PublicInstagramClient()
        val profile = client.profileMetadata("instagram")
        assertFalse(profile.isPrivate)
        assertNotNull(profile.avatarUrl)
        assertNotNull(profile.followerCount)
        val feed = client.feed(profile.id, null)
        val first = feed.getJSONArray("items").getJSONObject(0)
        val code = first.optString("code").ifBlank { first.getString("shortcode") }
        val post = client.post(code, LinkParser.Parsed.Post.Kind.P)
        assertEquals(code, post.shortcode)
        assertTrue(post.items.isNotEmpty())
        assertTrue(post.items.all { if (it.isVideo) it.videoVariants.isNotEmpty() else it.imageUrl != null })
    }
}
