package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class GeniusLyricsScraperTest {
    @Test fun `only public lyrics containers are read and line breaks are preserved`() {
        val html = """
            <html><body>
              <div data-description="metadata">Not lyrics</div>
              <div data-lyrics-container="true">[Verse 1]<br/>First line<br/>Second line</div>
              <div data-lyrics-container="true">[Chorus]<br/>A chorus line</div>
              <script>must not be included</script>
            </body></html>
        """.trimIndent()
        assertEquals("[Verse 1]\nFirst line\nSecond line\n\n[Chorus]\nA chorus line",
            GeniusLyricsScraper.parseLyrics(html))
    }

    @Test fun `empty pages and non Genius song urls are rejected`() {
        assertNull(GeniusLyricsScraper.parseLyrics("<html><body><p>no lyric markup</p></body></html>"))
        assertTrue(GeniusLyricsScraper.isOfficialSongUrl("https://genius.com/example-song-lyrics"))
        assertFalse(GeniusLyricsScraper.isOfficialSongUrl("https://genius.com.evil.invalid/example-song-lyrics"))
        assertFalse(GeniusLyricsScraper.isOfficialSongUrl("http://genius.com/example-song-lyrics"))
        assertFalse(GeniusLyricsScraper.isOfficialSongUrl("https://genius.com/some-page"))
    }
}
