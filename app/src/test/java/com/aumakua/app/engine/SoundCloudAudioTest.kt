package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SoundCloudAudioTest {
    private fun root(formats: String) = JSONObject("""{"id":"123","title":"Track","uploader":"Artist","formats":$formats}""")
    @Test fun `selects highest real source bitrate without relabeling it as 320`() {
        val audio = SoundCloudAudio.parse(root("""[{"format_id":"hls_mp3_128","abr":128},{"format_id":"aac_256","abr":256}]""")).audio!!
        assertEquals("aac_256", audio.select(null).id)
        assertEquals(256, audio.select(null).kbps)
        assertEquals("hls_mp3_128", audio.select(128).id)
        assertEquals(128, audio.select(128).kbps)
    }

    @Test fun `sub-128kbps sources are refused instead of upscaled`() {
        try {
            SoundCloudAudio.parse(root("""[{"format_id":"mp3_96","abr":96}]"""))
            fail("Must not upscale low-quality source")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("soundcloud-source-quality-unavailable"))
            assertTrue(e.stage.contains("formats=1:max_abr=96:originals=0:previews=0"))
        }
    }
    @Test fun `original lossless wins and 320 stream remains an explicit choice`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"download","ext":"flac"},{"format_id":"mp3_320","abr":320}]"""))
        assertEquals("download", media.audio!!.select().id)
        assertEquals("mp3_320", media.audio!!.select(320).id)
        assertFalse(media.isVideo)
        assertTrue(media.hasAudio)
    }

    @Test fun `automatic selection prefers 320 then falls back to at least 256`() {
        val with320 = SoundCloudAudio.parse(root("""[
            {"format_id":"mp3_128","abr":128},
            {"format_id":"aac_256","abr":256},
            {"format_id":"mp3_320","abr":320}
        ]"""))
        assertEquals(320, with320.audio!!.select().kbps)

        val without320 = SoundCloudAudio.parse(root("""[
            {"format_id":"mp3_128","abr":128},
            {"format_id":"aac_256","abr":256}
        ]"""))
        assertEquals(256, without320.audio!!.select().kbps)
    }

    @Test fun `128 is available only as an explicit lower-tier choice`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"mp3_128","abr":128}]"""))
        try {
            media.audio!!.select()
            fail("128 kbps must not be selected automatically")
        } catch (e: AppError.ExternalAccessBlocked) {
            assertTrue(e.stage.startsWith("soundcloud-source-quality-unavailable"))
        }
        assertEquals(128, media.audio!!.selectExplicitLowerTier()?.kbps)
        assertEquals(128, media.audio!!.select(128).kbps)
    }

    @Test fun `explicit lower tier chooses the highest advertised bitrate below 256`() {
        val media = SoundCloudAudio.parse(root("""[
            {"format_id":"mp3_128","abr":128},
            {"format_id":"mp3_192","abr":192}
        ]"""))
        assertEquals(192, media.audio!!.selectExplicitLowerTier()?.kbps)
    }
    @Test fun `source duration is retained for full-track acceptance`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"mp3_160","abr":160}]""").put("duration", 245.75))
        assertEquals(245_750L, media.durationMs)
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
