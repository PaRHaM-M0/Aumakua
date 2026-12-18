package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InstagramWebMediaTest {
    private fun page(id: Int, next: Boolean) = """{"data":{"highlights":{"edges":[{"node":{"id":"highlight:$id","user":{"pk":"123"}}}],"page_info":{"has_next_page":$next,"end_cursor":"next"}}}}"""

    @Test fun `tray can use known requested owner when nodes omit user and page info`() {
        val root = JSONObject("""{"data":{"highlights":{"edges":[{"node":{"id":"highlight:42","title":"Fixture"}}]}}}""")
        assertEquals("highlight:42", InstagramWebMedia.highlights(root, "123").nodes.single().getString("id"))
        assertNull(InstagramWebMedia.highlights(root, "123").next)
    }

    @Test fun `highlight owner suffix is verified rather than used as authorization`() {
        InstagramWebMedia.requireOwner(JSONObject("""{"user":{"pk":"123"}}"""), "123")
        InstagramWebMedia.requireOwner(JSONObject("""{"items":[{"user":{"pk":"123"}}]}"""), "123")
        for (body in listOf("{}", """{"user":{"pk":"999"}}""", """{"user":{"id":"opaque"}}""")) {
            try { InstagramWebMedia.requireOwner(JSONObject(body), "123"); fail() }
            catch (e: AppError.PublicAccessBlocked) { assertEquals("highlight-owner-mismatch", e.stage) }
        }
    }

    @Test fun `highlight tray follows real continuation without legacy query hash`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(page(1, true)))
            server.enqueue(MockResponse().setBody(page(2, false)))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val tray = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).highlightTray("123").getJSONArray("tray")
            assertEquals(2, tray.length())
            repeat(2) {
                val request = server.takeRequest()
                assertEquals("/api/graphql", request.path)
                val body = java.net.URLDecoder.decode(request.body.readUtf8(), "UTF-8")
                assertTrue(body.contains("26970053832668570"))
                assertTrue(body.contains("\"first\":100"))
                if (it == 1) assertTrue(body.contains("\"after\":\"next\""))
                assertFalse(request.getHeader("Cookie").orEmpty().contains("sessionid="))
            }
        }
    }

    @Test fun `repeated highlight page cannot loop or silently succeed`() {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody(page(1, true))) }
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            try { PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).highlightTray("123"); fail() }
            catch (e: AppError.PublicAccessBlocked) { assertEquals("highlight-pagination-stalled", e.stage) }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `highlight owner cannot be silently substituted`() {
        try { InstagramWebMedia.highlights(JSONObject(page(1, false)), "999"); fail() }
        catch (e: AppError.PublicAccessBlocked) { assertEquals("highlight-owner-mismatch", e.stage) }
    }

    @Test fun `highlight media uses matching reel not first returned reel`() {
        val root = JSONObject("""{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"highlight:1","items":[]},{"id":"highlight:2","items":[{"pk":"22","media_type":1}]}]}}}""")
        assertEquals("22", InstagramWebMedia.reel(root, "highlight:2")!!.getJSONArray("items").getJSONObject(0).getString("pk"))
        try { InstagramWebMedia.reel(root, "highlight:3"); fail() }
        catch (e: AppError.PublicAccessBlocked) { assertEquals("web-reel-identity-mismatch", e.stage) }
    }

    @Test fun `HTTP200 GraphQL rate limit stops subsequent endpoints`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"errors":[{"code":1675004,"message":"Rate limit exceeded"}]}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            try { client.storyReels("123"); fail() } catch (_: AppError.RateLimited) { }
            try { client.highlightTray("123"); fail() } catch (_: AppError.RateLimited) { }
            assertEquals(1, server.requestCount)
        }
    }
}
