package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicSearchTest {
    @Test fun `deezer metadata does not promote a preview URL to a download`() {
        val track = MusicSearch.parseDeezer(JSONObject("""{"data":[{"id":123,"title":"Track","artist":{"name":"Artist"},"preview":"https://preview.invalid/30sec.mp3","album":{"cover_xl":"https://art.invalid/cover.jpg"}}]}""")).single()
        assertEquals("https://www.deezer.com/track/123", track.url)
        assertEquals("Artist", track.artist)
        assertEquals(MusicSearch.Service.DEEZER, track.service)
    }
    @Test fun `music links reject credential and port spoofing`() {
        assertNull(MusicSearch.linkService("https://open.spotify.com@evil.invalid/track/x"))
        assertNull(MusicSearch.linkService("https://open.spotify.com:444/track/x"))
        assertEquals(MusicSearch.Service.SPOTIFY, MusicSearch.linkService("https://open.spotify.com/track/x?si=tracking"))
    }
    @Test fun `soundcloud search never accepts arbitrary extractor URLs`() {
        val tracks = MusicSearch.parseSoundCloud(JSONObject("""{"entries":[{"id":"1","title":"Good","url":"https://soundcloud.com/artist/track?utm_source=share"},{"id":"2","url":"https://evil.invalid/file"}]}"""))
        assertEquals(1, tracks.size)
        assertFalse(tracks.single().url.contains("utm_source"))
    }
}
