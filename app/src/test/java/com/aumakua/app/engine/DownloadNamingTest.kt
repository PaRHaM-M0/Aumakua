package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DownloadNamingTest {
    @Test fun `sample links and common YouTube forms resolve exact video with no share trackers`() {
        for (url in listOf("https://youtu.be/8vpN5ILAK0Q?is=pPm68KEjfdng4ev0",
            "https://m.youtube.com/watch?v=8vpN5ILAK0Q&si=abc", "https://youtube.com/shorts/8vpN5ILAK0Q?si=abc",
            "https://www.youtube.com/embed/8vpN5ILAK0Q", "https://music.youtube.com/watch?v=8vpN5ILAK0Q")) {
            val link = ServiceLinks.parse(url)!!
            assertEquals("https://www.youtube.com/watch?v=8vpN5ILAK0Q", ServiceLinks.extractionUrl(link))
        }
        assertEquals(ServiceLinks.Service.PINTEREST, ServiceLinks.parse("https://pin.it/3ri58b3kj")?.service)
        assertEquals("youtube-shorts", DownloadNames.externalKind(ServiceLinks.parse("https://youtube.com/shorts/8vpN5ILAK0Q")!!))
    }
    @Test fun `Pinterest shortener intermediate is redirect only and cannot escape provider`() {
        val route = "https://www.pinterest.com/url_shortener/3ri58b3kj/redirect/"
        assertNull(ServiceLinks.parse(route))
        assertEquals(route, ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, route))
        val api = route.replace("www.pinterest.com", "api.pinterest.com")
        assertEquals(api, ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, api))
        assertNull(ServiceLinks.parse(api))
        assertNull(ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, "https://attacker.test/url_shortener/abc/redirect/"))
        assertNull(ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, "https://pinterest.com/accounts/login/"))
        assertNull(ServiceLinks.redirectUrl(ServiceLinks.Service.YOUTUBE, route))
    }
    @Test fun `download names encode kind owner UTC download time ID and ordered slide`() {
        assertEquals("owner_reel_ABC_02.mp4", DownloadNames.media("reel", "owner", "ABC", 0, 2, "mp4"))
        val post = PostInfo(mediaId = "service:42", shortcode = "ABC", permalink = "https://example.test/p/ABC",
            type = PostType.POST, caption = null, takenAt = null, receivedAt = 0, ownerUsername = "owner",
            ownerUrl = "https://example.test/owner", likeCount = null, commentCount = null, viewCount = null,
            location = null, taggedUsers = emptyList(), hashtags = emptyList(), items = emptyList(), thumbUrl = null)
        assertEquals("ABC", DownloadNames.pageId(post))
        assertEquals("42", DownloadNames.pageId(post.copy(shortcode = null)))
        assertEquals("owner_highlight_123.zip", DownloadNames.root("highlight", "owner", "123", 0) + ".zip")
        assertEquals("1_2.jpg", Packagers.zipMediaFileName(0, 1, 3, "anything.jpg"))
    }
    @Test fun `owner prefix groups every content type and service under the same page`() {
        for (kind in listOf("post", "reel", "story", "highlight", "youtube", "youtube-shorts", "x", "pinterest")) {
            assertTrue(DownloadNames.root(kind, "corvette", "ABC123", 0).startsWith("corvette_${kind}_"))
        }
    }
    @Test fun `numeric uploader never duplicates ID and opaque identities stay short`() {
        assertEquals("pinterest_123456789.jpg", DownloadNames.media("pinterest", "123456789", "123456789", 0, 1, "jpg"))
        val opaque = DownloadNames.media("pinterest", "", "e1_" + "A".repeat(52), 0, 1, "mp4")
        assertTrue(opaque.length < 30)
        assertEquals(opaque, DownloadNames.media("pinterest", "", "e1_" + "A".repeat(52), 100, 1, "mp4"))
        assertEquals("Parhamofficial_Cool_Crafts", DownloadNames.boardRoot("Parhamofficial", "Cool Crafts", "42", 0))
    }
    @Test fun `image candidates outrank thumbnail and lower resolution display URL`() {
        val node = JSONObject("""{"display_url":"https://cdn.test/small.jpg","dimensions":{"width":320,"height":320},
          "image_versions2":{"candidates":[{"url":"https://cdn.test/large.jpg","width":1440,"height":1440}]}}""")
        assertEquals("https://cdn.test/large.jpg", BestImage.from(node))
    }
}
