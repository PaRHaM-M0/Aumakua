package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExternalFeedbackTest {
    @Test fun `regional Pinterest and sent links are accepted but lookalikes rejected`() {
        for (url in listOf("https://www.pinterest.co.uk/pin/123/", "https://pinterest.de/pin/a-title--123/sent/", "https://pin.it/abc"))
            assertEquals(ServiceLinks.Service.PINTEREST, ServiceLinks.parse(url)?.service)
        assertNull(ServiceLinks.parse("https://www.pinterest.de.attacker.test/pin/123/"))
        assertNull(ServiceLinks.parse("https://pinterest.com/pin/not-a-pin/"))
    }
    @Test fun `Pinterest image uses largest served image not guessed original`() {
        val data = JSONObject("""{"id":"123","title":"A pin","description":"Caption","images":{
          "small":{"url":"https://i.pinimg.com/236x/a.jpg","width":236,"height":300},
          "large":{"url":"https://i.pinimg.com/736x/a.jpg?sig=x","width":736,"height":900}}}""")
        val item = PinterestPublic.parseImages(data, "123")!!.single()
        assertFalse(item.isVideo)
        assertEquals("https://i.pinimg.com/736x/a.jpg?sig=x", item.directUrl)
        assertEquals("Caption", item.caption)
        assertEquals("pinterest.pin.title", item.metadataSources["title"])
        assertEquals("unavailable:pinterest.pin.owner-empty", item.metadataSources["owner"])
        assertEquals("pinterest.pin.description", item.metadataSources["caption"])
        assertEquals("pinterest.pin.images.large.url", item.metadataSources["cover"])
        assertEquals("pinterest.pin.images.small.url", item.metadataSources["thumbnail"])
        assertFalse(item.metadataSources.values.any { it.contains("sig=x") || it.startsWith("https:") })
        assertNull(PinterestPublic.parseImages(data.put("videos", JSONObject()), "123"))
    }
    @Test fun `readable names retain Unicode and real container and exclude path controls`() {
        val name = DownloadNames.media("youtube", "owner عنوان / :?", "abc123", 0, 1, "mkv")
        assertTrue(name.contains("عنوان")); assertTrue(name.contains("owner")); assertTrue(name.endsWith("abc123.mkv"))
        assertFalse(name.contains('/')); assertFalse(name.contains(':')); assertFalse(name.contains('?'))
    }
    @Test fun `Pinterest resource refusals surface safe provider stage codes`() {
        val forbidden = PinterestPublic.resourceHttpFailure(403) as com.aumakua.app.core.AppError.ExternalAccessBlocked
        assertEquals("pinterest-resource-http-403", forbidden.stage)
        assertEquals("err_external_access_blocked", forbidden.messageKey)
        assertSame(com.aumakua.app.core.AppError.RateLimited, PinterestPublic.resourceHttpFailure(429))
        assertSame(com.aumakua.app.core.AppError.NotFound, PinterestPublic.resourceHttpFailure(404))
    }

    @Test fun `diagnostic classification does not return upstream URL or token`() {
        assertEquals("youtube-verification", ExternalFailure.classify("Sign in to confirm you're not a bot https://secret.test?token=secret"))
        assertEquals("youtube-token", ExternalFailure.classify("Missing PO Token https://example.test?token=secret"))
        assertEquals("external-http-403", ExternalFailure.classify("HTTP Error 403: Forbidden https://secret.test?token=secret"))
        assertEquals("download-disabled", ExternalFailure.classify("This track is not available for download"))
        assertEquals("external-extractor-or-access", ExternalFailure.classify("unknown https://secret.test"))
    }
}
