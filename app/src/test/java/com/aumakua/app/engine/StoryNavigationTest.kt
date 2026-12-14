package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StoryNavigationTest {
    private fun playlist() = JSONArray().put(JSONObject().put("type", "video")
        .put("thumbnailUrl", "https://img.cdninstagram.com/photo.jpg")
        .put("videoUrl", java.util.Base64.getEncoder().encodeToString("https://video.cdninstagram.com/a.mp4".toByteArray()))
        .put("createdTime", 1770000000))

    @Test fun requestsExactReportedCollectionWithOnlySiteIssuedPublicCookies() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>").setHeader("Set-Cookie", "viewer=PUBLIC_SESSION; Path=/; HttpOnly"))
            server.enqueue(MockResponse().setBody(playlist().toString()))
            val items = StoryNavigation(server.url("/").toString().trimEnd('/')).highlight("17924033100182948")
            assertEquals(1, items.size)
            assertTrue(items.single().mediaId.startsWith("storynav:"))
            assertEquals("https://video.cdninstagram.com/a.mp4", items.single().videoUrl)
            val home = server.takeRequest()
            assertNull(home.getHeader("Cookie"))
            val api = server.takeRequest()
            assertEquals("/get-highlight-stories", api.path)
            assertEquals("PUBLIC_CSRF", api.getHeader("X-CSRF-TOKEN"))
            assertEquals("viewer=PUBLIC_SESSION", api.getHeader("Cookie"))
            assertEquals("highlight:17924033100182948", JSONObject(api.body.readUtf8()).getString("highlightId"))
        }
    }
    @Test fun rejectsMalformedAndUnreviewedDecodedMediaWithoutDroppingItems() {
        assertNull(StoryNavigation.decode(java.util.Base64.getEncoder().encodeToString("https://127.0.0.1/a".toByteArray())))
        assertNull(StoryNavigation.decode("https://cdninstagram.com.evil.test/a"))
        val bad = playlist().put(JSONObject().put("type", "video").put("thumbnailUrl", "https://img.cdninstagram.com/p.jpg"))
        try { StoryNavigation.parse(bad); fail("Must not return a partial collection") }
        catch (_: AppError.PublicAccessBlocked) { }
    }
    @Test fun refusesAndStopsWithoutFetchingPlaylistOrFollowingRedirect() {
        for (code in listOf(302, 403, 429)) MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(code).setHeader("Location", server.url("/other")))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).highlight("17924033100182948"); fail("Refusal") }
            catch (_: AppError) { }
            assertEquals(1, server.requestCount)
        }
    }
}
