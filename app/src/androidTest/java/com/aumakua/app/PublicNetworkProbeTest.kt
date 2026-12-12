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
    @Test fun anonymousProfileFeedAndMediaRoundTrip() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePublic") == "true")
        val client = PublicInstagramClient()
        val profile = ProfileParser.parse(client.profile("instagram"), "instagram")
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
