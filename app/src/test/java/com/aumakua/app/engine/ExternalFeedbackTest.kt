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
        assertNull(PinterestPublic.parseImages(data.put("videos", JSONObject()), "123"))
    }
    @Test fun `readable names retain Unicode and real container and exclude path controls`() {
        val media = ExternalMedia("abc123", "عنوان / a video: test?", "owner", null, emptyList(), true)
        val name = ExternalFileNames.media(ServiceLinks.Service.YOUTUBE, media, 1, "mkv")
        assertTrue(name.contains("عنوان")); assertTrue(name.contains("owner")); assertTrue(name.endsWith("_01.mkv"))
        assertFalse(name.contains('/')); assertFalse(name.contains(':')); assertFalse(name.contains('?'))
    }
    @Test fun `diagnostic classification does not return upstream URL or token`() {
        assertEquals("youtube-verification", ExternalFailure.classify("Sign in to confirm you're not a bot https://secret.test?token=secret"))
        assertEquals("youtube-token", ExternalFailure.classify("Missing PO Token https://example.test?token=secret"))
        assertEquals("external-extractor-or-access", ExternalFailure.classify("unknown https://secret.test"))
    }
}
