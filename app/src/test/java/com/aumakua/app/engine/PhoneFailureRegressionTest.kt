package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PhoneFailureRegressionTest {
    @Test fun `403 does not suppress a different endpoint and refresh reopens refused endpoint`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            try { client.publicJson("/api/v1/a/"); fail() } catch (_: AppError.PublicAccessBlocked) { }
            try { client.publicJson("/api/v1/a/"); fail() } catch (_: AppError.PublicAccessBlocked) { }
            assertTrue(client.publicJson("/api/v1/b/").getBoolean("ok"))
            assertEquals(2, server.requestCount)
            client.invalidateProfile(null)
            assertTrue(client.publicJson("/api/v1/a/").getBoolean("ok"))
            assertEquals(3, server.requestCount)
        }
    }
    @Test fun `manual refresh never clears genuine rate limit`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429)); server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            try { client.publicJson("/api/v1/a/"); fail() } catch (_: AppError.RateLimited) { }
            client.invalidateProfile(null)
            try { client.publicJson("/api/v1/b/"); fail() } catch (_: AppError.RateLimited) { }
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun `exact metadata count only for matching account never rounded totals`() {
        fun html(count: String) = """<meta property="og:url" content="https://www.instagram.com/sample/">
            <meta property="og:description" content="12M Followers, 10 Following, $count Posts">"""
        assertEquals(1234L, PublicProfileHtml.exactPostCount(html("1,234"), "sample"))
        assertNull(PublicProfileHtml.exactPostCount(html("1.2M"), "sample"))
        assertNull(PublicProfileHtml.exactPostCount(html("1234"), "other"))
    }
    @Test fun `RSS consumes text CDATA and literal nested img without losing entries`() {
        for (description in listOf("<![CDATA[<img src='https://i.pinimg.com/a.jpg'>]]>",
            "&lt;img src='https://i.pinimg.com/a.jpg'&gt;", "<img src='https://i.pinimg.com/a.jpg'/>")) {
            val feed = PinterestRss.parse("""<rss><channel><title>Board</title><item>
                <link>https://www.pinterest.com/pin/123/</link><description>$description</description>
                </item></channel></rss>""")
            assertEquals(1, feed.entries.size)
            assertEquals("https://i.pinimg.com/a.jpg", feed.entries.single().image)
        }
    }
    @Test fun `shared board identity is preserved for RSS resources and widgets`() {
        val board = ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!
        assertEquals("https://www.pinterest.com/Parhamofficial/cool-crafts/", board.url)
        assertEquals("https://www.pinterest.com/Parhamofficial/cool-crafts.rss", PinterestRss.rssUrl(board))
    }
    @Test fun `opaque RSS identity is valid only for served feed content and trusted origin`() {
        val url = "https://www.pinterest.com/pin/e1_ABCDEFGHIJKLMNOPQRSTUV/"
        assertEquals(url, PinterestRss.pinUrl(url + "?tracking=removed"))
        val feed = PinterestRss.parse("""<rss><channel><item><link>$url</link>
            <description><![CDATA[<img src="https://i.pinimg.com/236x/a.jpg">]]></description></item></channel></rss>""")
        assertEquals(1, feed.entries.size)
        assertEquals(url, feed.entries.single().pin)
        assertNull(PinterestRss.pinUrl("https://www.pinterest.com.evil.example/pin/e1_ABCDEFGHIJKLMNOPQRSTUV/"))
        assertNull(PinterestRss.pinUrl("https://www.pinterest.com/login/"))
        assertNull(PinterestRss.pinUrl("https://www.pinterest.com/pin/e1_short/"))
    }

}
