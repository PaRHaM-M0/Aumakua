package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class PinterestImageQualityTest {
    private val hash = "ab/cd/ef/abcdef0123456789abcdef0123456789ab.jpg"
    @Test fun `one same-hash original candidate precedes served renditions without fake dimensions`() {
        val served = "https://i.pinimg.com/564x/$hash"
        val item = ExternalMedia("1", "pin", "owner", served, emptyList(), false, isVideo = false,
            directUrl = served, imageRenditions = listOf(ExternalImage(served, 564, 800)))
        assertEquals(listOf("https://i.pinimg.com/originals/$hash", served), PinterestImageQuality.downloadCandidates(item))
        assertEquals(564, item.imageRenditions.single().width)
        assertFalse(item.rssPhoto)
    }
    @Test fun `candidate never changes video or untrusted hosts or signed URL paths`() {
        for (url in listOf("https://evil.test/564x/$hash", "http://i.pinimg.com/564x/$hash",
            "https://i.pinimg.com/564x/$hash?token=x", "https://user@i.pinimg.com/564x/$hash",
            "https://i.pinimg.com:443/564x/$hash", "https://i.pinimg.com/564x/../$hash")) {
            assertNull(url, PinterestImageQuality.originalCandidate(url))
        }
        val served = "https://i.pinimg.com/564x/$hash"
        assertEquals(listOf(served), PinterestImageQuality.downloadCandidates(
            ExternalMedia("1", "video", "owner", served, emptyList(), false, directUrl = served)))
    }
}
