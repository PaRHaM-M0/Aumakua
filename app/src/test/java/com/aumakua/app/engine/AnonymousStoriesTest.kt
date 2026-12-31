package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AnonymousStoriesTest {
    private fun payload(reels: String) = JSONObject("""{"status":"success","user":{"username":"realrudyreyes","is_private":false,"reels":$reels}}""")

    @Test fun opaqueHandlesBecomePublicProxyUrlsWithoutDecoding() {
        val items = AnonymousStories.parse(payload("""[{"id":"4051383904723512573","is_video":true,"display_url":"opaque image+/=","video_url":"opaque video+/="}]"""))
        assertEquals(1, items.size)
        assertTrue(items.single().isVideo)
        val url = items.single().videoUrl!!
        assertTrue(AnonymousStories.isProxy(url))
        assertFalse(url.contains("opaque video"))
        assertEquals(AnonymousStories.ORIGIN, AnonymousStories.referer(url))
        assertNull(items.single().takenAt) // no invented timestamps
    }

    @Test fun livePathRequiresExplicitMatchingOwnerAndPrivacy() {
        val correct = payload("[]")
        assertTrue(AnonymousStories.parse(correct, "realrudyreyes").isEmpty())
        for (wrong in listOf(
            JSONObject(correct.toString()).apply { getJSONObject("user").put("username", "another_public_user") },
            JSONObject(correct.toString()).apply { getJSONObject("user").remove("is_private") },
        )) {
            try { AnonymousStories.parse(wrong, "realrudyreyes"); fail("unverified owner/privacy accepted") }
            catch (_: AppError.PublicAccessBlocked) { }
        }
    }

    @Test fun providerLabelsNeverBecomeFakeInstagramMediaIds() {
        fun reel(label: String) = AnonymousStories.parse(payload("""[{"id":"$label","is_video":true,"display_url":"poster","video_url":"opaque","video_url_filename":"stable.mp4"}]""")).single()
        val first = reel("OXZuEbP")
        val refreshed = reel("6iUKvTS")
        assertNotNull(first.providerKey)
        assertTrue(first.mediaId.startsWith("viewer:"))
        assertEquals(first.mediaId, refreshed.mediaId)
        val link = "https://www.instagram.com/stories/realrudyreyes/#aumakua_public_story=${first.providerKey}"
        val parsed = LinkParser.parse(link) as LinkParser.Parsed.Story
        assertNull(parsed.mediaId)
        assertEquals(first.providerKey, parsed.providerKey)
        assertFalse(LinkParser.sameMediaId(first.mediaId, "4051383904723512573"))
    }

    @Test fun emptyNeedsExplicitSuccessAndReels() {
        assertTrue(AnonymousStories.parse(payload("[]")).isEmpty())
        for (bad in listOf("{}", """{"status":"success","user":{}}""", """{"status":"error","user":{"reels":[]}}""")) {
            try { AnonymousStories.parse(JSONObject(bad)); fail("unverified empty accepted") } catch (_: AppError) { }
        }
    }

    @Test fun refusesPrivateOrMissingVideoAndUnreviewedOrigins() {
        for (json in listOf(
            """{"status":"success","user":{"is_private":true,"reels":[]}}""",
            payload("""[{"id":"123","is_video":true,"display_url":"poster"}]""").toString(),
            payload("""[{"id":"123","display_url":"https://localhost/private"}]""").toString(),
        )) {
            try { AnonymousStories.parse(JSONObject(json)); fail("unsafe payload accepted") } catch (_: AppError) { }
        }
        assertFalse(AnonymousStories.isProxy("https://cdn.iqsaved.com.evil.invalid/img2.php?url=a"))
        assertFalse(AnonymousStories.isProxy("https://user:secret@cdn.iqsaved.com/img2.php?url=a"))
    }

    @Test fun normalSocketFlowNeverSendsInstagramCredentialsAndHandlesPing() {
        MockWebServer().use { server ->
            for (text in listOf("""{"token":"test-service-session"}""", """0{"sid":"test_sid"}""", "ok", "40{}", "ok", "2", "ok",
                "42[\"searchResult\",{\"data\":" + payload("""[{"id":"123","display_url":"poster"}]""") + "}]"))
                server.enqueue(MockResponse().setBody(text))
            val stories = AnonymousStories(server.url("/").toString().trimEnd('/')).stories("realrudyreyes")
            assertEquals("123", stories.single().mediaId)
            assertEquals(8, server.requestCount)
            repeat(8) { i ->
                val request = server.takeRequest()
                assertNull(request.getHeader("Cookie"))
                assertNull(request.getHeader("Authorization"))
                if (i == 4) {
                    val event = org.json.JSONArray(request.body.readUtf8().removePrefix("42"))
                    assertEquals("stories", event.getJSONObject(1).getString("serverType"))
                    assertEquals("realrudyreyes", event.getJSONObject(1).getString("username"))
                }
            }
        }
    }

    @Test fun refusalAndRedirectStopImmediately() {
        for (status in listOf(302, 403, 429)) MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(status).addHeader("Location", "https://instagram.com/"))
            try { AnonymousStories(server.url("/").toString().trimEnd('/')).stories("realrudyreyes"); fail("refusal ignored") }
            catch (_: AppError) { }
            assertEquals(1, server.requestCount)
        }
    }
}
