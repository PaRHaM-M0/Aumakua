package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class PublicRedirectCacheTest {
    private val short = ServiceLinks.parse("https://pin.it/4qgNPmofs")!!
    private val board = "https://www.pinterest.com/Parhamofficial/blue/"
    @Test fun `successful preview resolution is reusable but expires`() {
        var time = 10L
        val cache = PublicRedirectCache({ time }, 100)
        cache.put(short, board)
        assertEquals(board, cache.get(short))
        time = 110
        assertNull(cache.get(short))
    }
    @Test fun `never cache cross provider or internal redirect endpoints`() {
        val cache = PublicRedirectCache()
        for (url in listOf("https://youtu.be/AVgcB5JUAAA", "https://api.pinterest.com/url_shortener/a/redirect/", "https://pin.it/other", "https://unrelated.example/")) {
            cache.put(short, url)
            assertNull(cache.get(short))
        }
    }
    @Test fun `pinterest share tracking and host alias use one canonical content key`() {
        val tracked = ServiceLinks.parse("https://pinterest.com/Parhamofficial/blue?sender=123&invite=abc")!!
        assertEquals(board, ServiceLinks.extractionUrl(tracked))
        assertEquals("https://www.pinterest.com/pin/12345/",
            ServiceLinks.extractionUrl(ServiceLinks.parse("https://www.pinterest.com/pin/12345/?sender=123")!!))
    }
    @Test fun `cache is bounded and uses access order`() {
        val cache = PublicRedirectCache(capacity = 2)
        val second = ServiceLinks.parse("https://pin.it/second")!!
        val third = ServiceLinks.parse("https://pin.it/third")!!
        cache.put(short, board); cache.put(second, board)
        assertNotNull(cache.get(short)); cache.put(third, board)
        assertNull(cache.get(second)); assertNotNull(cache.get(short)); assertNotNull(cache.get(third))
    }
}
