package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class GeniusLookupTest {
    @Test fun `search link encodes only bounded title and artist on official Genius host`() {
        val link = GeniusLookup.searchUrl("  Blue & Gold / Live  ", "Artist? Name")!!
        assertTrue(GeniusLookup.isOfficialSearchUrl(link))
        val query = URI(link).rawQuery!!.removePrefix("q=")
        assertEquals("Blue & Gold / Live Artist? Name", URLDecoder.decode(query, StandardCharsets.UTF_8.name()))
        assertTrue(link.length < 800)
    }

    @Test fun `blank titles do not create a guessed song link`() {
        assertNull(GeniusLookup.searchUrl(" \n ", "Artist"))
        assertFalse(GeniusLookup.isOfficialSearchUrl("https://genius.com.evil.invalid/search?q=Song"))
        assertFalse(GeniusLookup.isOfficialSearchUrl("https://user@genius.com/search?q=Song"))
        assertFalse(GeniusLookup.isOfficialSearchUrl("http://genius.com/search?q=Song"))
    }
}
