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
        assertNull("Untrusted host must not become a preview action", track.previewUrl)
        assertTrue("Do not erase the fact that the API advertised an unusable preview", track.previewAdvertised)
        assertEquals("preview.invalid", track.previewHost)
        assertEquals("host", track.previewRejected)
    }
    @Test fun `only Deezer preview CDN URLs are exposed for explicit preview playback`() {
        val root = JSONObject("""{"data":[{"id":124,"title":"Track","preview":"https://cdns-preview-7.dzcdn.net/stream/sample.mp3"}]}""")
        assertEquals("https://cdns-preview-7.dzcdn.net/stream/sample.mp3", MusicSearch.parseDeezer(root).single().previewUrl)
        assertTrue(MusicSearch.isValidDeezerPreview("https://cdnt-preview.dzcdn.net/stream/sample.mp3"))
        assertTrue(MusicSearch.isValidDeezerPreview("https://cdnt-preview.dzcdn.net/api/preview/sample"))
        assertFalse(MusicSearch.isValidDeezerPreview("https://cdns-preview-7.dzcdn.net.evil.invalid/stream/a.mp3"))
        assertFalse(MusicSearch.isValidDeezerPreview("http://cdns-preview-7.dzcdn.net/stream/a.mp3"))
    }
    @Test fun `music links reject credential and port spoofing`() {
        assertNull(MusicSearch.linkService("https://open.spotify.com@evil.invalid/track/x"))
        assertNull(MusicSearch.linkService("https://open.spotify.com:444/track/x"))
        assertEquals(MusicSearch.Service.SPOTIFY, MusicSearch.linkService("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=tracking"))
    }

    @Test fun `youtube music oembed resolves only title channel and a safe thumbnail`() {
        val id = "dQw4w9WgXcQ"
        val track = MusicSearch.parseYouTubeMusicOEmbed(id,
            JSONObject("""{"type":"video","title":"Song title","author_name":"Artist channel","thumbnail_url":"https://i.ytimg.com/vi/$id/hqdefault.jpg"}"""))
        assertEquals(MusicSearch.Service.YOUTUBE_MUSIC, track.service)
        assertEquals(id, track.id)
        assertEquals("Song title", track.title)
        assertEquals("Artist channel", track.artist)
        assertNull(track.previewUrl)
        assertTrue(track.url.startsWith("https://music.youtube.com/watch?v="))
        val untrustedThumbnail = MusicSearch.parseYouTubeMusicOEmbed(id,
            JSONObject("""{"type":"video","title":"Song title","author_name":"Artist channel","thumbnail_url":"https://evil.invalid/image.jpg"}"""))
        assertNull(untrustedThumbnail.cover)
    }

    @Test fun `music link classification requires track routes not just a provider hostname`() {
        assertNull(MusicSearch.linkService("https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC"))
        assertNull(MusicSearch.linkService("https://www.deezer.com/track/not-numeric"))
        assertNull(MusicSearch.linkService("https://music.youtube.com/watch?list=playlist"))
        assertEquals(MusicSearch.Service.DEEZER, MusicSearch.linkService("https://www.deezer.com/track/123"))
        assertEquals(MusicSearch.Service.SOUNDCLOUD, MusicSearch.linkService("https://soundcloud.com/artist/track"))
    }


    @Test fun `plain title searches Deezer first and keeps SoundCloud independent`() {
        assertEquals(listOf(MusicSearch.Service.DEEZER, MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.SPOTIFY),
            MusicSearch.sourceOrder(null))
        assertEquals(listOf(MusicSearch.Service.SOUNDCLOUD), MusicSearch.sourceOrder(MusicSearch.Service.SOUNDCLOUD))
    }

    @Test fun `soundcloud search never accepts arbitrary extractor URLs`() {
        val tracks = MusicSearch.parseSoundCloud(JSONObject("""{"entries":[{"id":"1","title":"Good","url":"https://soundcloud.com/artist/track?utm_source=share"},{"id":"2","url":"https://evil.invalid/file"}]}"""))
        assertEquals(1, tracks.size)
        assertFalse(tracks.single().url.contains("utm_source"))
    }
    @Test fun `soundcloud parser supports wider bounded probes without changing UI default`() {
        val entries = org.json.JSONArray()
        for (id in 1..50) entries.put(org.json.JSONObject().put("id", id.toString())
            .put("title", "Track $id").put("url", "https://soundcloud.com/artist/track-$id"))
        val root = JSONObject().put("entries", entries)
        assertEquals(5, MusicSearch.parseSoundCloud(root).size)
        assertEquals(10, MusicSearch.parseSoundCloud(root, 10).size)
        assertEquals(50, MusicSearch.parseSoundCloud(root, 50).size)
        assertThrows(IllegalArgumentException::class.java) { MusicSearch.parseSoundCloud(root, 51) }
    }
}
