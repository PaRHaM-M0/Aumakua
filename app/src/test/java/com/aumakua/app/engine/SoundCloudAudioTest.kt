package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SoundCloudAudioTest {
    private fun root(formats: String) = JSONObject("""{"id":"123","title":"Track","uploader":"Artist","formats":$formats}""")
    @Test fun `128 and 256 streams are never advertised as 320`() {
        try {
            SoundCloudAudio.parse(root("""[{"format_id":"hls_mp3_128","abr":128},{"format_id":"aac_256","abr":256}]"""))
            fail("Must not silently transcode or downgrade")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("soundcloud-320-source-unavailable"))
            assertTrue(e.stage.contains("formats=2:max_abr=256:originals=0:previews=0"))
        }
    }
    @Test fun `original lossless wins and 320 stream remains an explicit choice`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"download","ext":"flac"},{"format_id":"mp3_320","abr":320}]"""))
        assertEquals("download", media.audio!!.select(null).id)
        assertEquals("mp3_320", media.audio!!.select(320).id)
        assertFalse(media.isVideo)
        assertTrue(media.hasAudio)
    }
    @Test fun `preview is never accepted even if it reports 320`() {
        try { SoundCloudAudio.parse(root("""[{"format_id":"preview_320","abr":320}]""")); fail() }
        catch (_: AppError.ExternalAccessBlocked) { }
    }
    @Test fun `ordinary info prose is not invented lyrics`() {
        assertNull(SoundCloudAudio.explicitLyrics("Behind the track\nI recorded this song in my bedroom. Follow my page."))
        assertEquals("First lyric line\nSecond lyric line", SoundCloudAudio.explicitLyrics(
            "Behind the track\nLyrics:\nFirst lyric line\nSecond lyric line\nhttps://example.com"))
    }
    @Test fun `original artwork is preferred without changing its extension`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"mp3_320","abr":320}]""").put("thumbnails",
            org.json.JSONArray("""[{"id":"original","url":"https://i1.sndcdn.com/art-original.png"}]""")))
        assertEquals("https://i1.sndcdn.com/art-original.png", media.thumbnail)
        assertTrue(media.audio!!.artworkOriginal)
    }
    @Test fun `soundcloud routing accepts tracks not profile or playlist`() {
        assertEquals(ServiceLinks.Service.SOUNDCLOUD, ServiceLinks.parse("https://soundcloud.com/artist/track")?.service)
        assertNull(ServiceLinks.parse("https://soundcloud.com/artist"))
        assertNull(ServiceLinks.parse("https://soundcloud.com/artist/sets/album"))
        assertNull(ServiceLinks.parse("https://soundcloud.com.evil.example/artist/track"))
    }
}
