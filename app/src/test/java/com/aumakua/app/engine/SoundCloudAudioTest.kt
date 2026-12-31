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
        try { audio.select(128); fail("Explicit selection must not allow a source below 256 kbps") }
        catch (e: AppError.ExternalAccessBlocked) { assertTrue(e.stage.startsWith("soundcloud-source-below-minimum")) }
    }

    @Test fun `sub-256kbps sources are refused instead of upscaled`() {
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

    @Test fun `original mp3 with size and duration is a candidate but needs measured bitrate validation`() {
        val media = SoundCloudAudio.parse(root("""[
            {"format_id":"download","ext":"mp3","filesize":14400000},
            {"format_id":"mp3_160","abr":160}
        ]""").put("duration", 360.0))
        val selected = media.audio!!.select()
        assertEquals("download", selected.id)
        assertNull(selected.kbps) // The source never advertised an exact ABR.
        assertEquals(320, selected.estimatedKbps)
        assertEquals(320, selected.minimumOutputKbps)
    }

    @Test fun `original estimated at 256 uses minimum floor and unknown-size original is not auto accepted`() {
        val estimated256 = SoundCloudAudio.parse(root("""[
            {"format_id":"download","ext":"mp3","filesize":11520000},
            {"format_id":"mp3_160","abr":160}
        ]""").put("duration", 360.0))
        val selected = estimated256.audio!!.select()
        assertEquals("download", selected.id)
        assertEquals(256, selected.estimatedKbps)
        assertEquals(256, selected.minimumOutputKbps)

        val unknown = SoundCloudAudio.parse(root("""[
            {"format_id":"download","ext":"mp3"},
            {"format_id":"mp3_160","abr":160}
        ]""").put("duration", 360.0))
        try { unknown.audio!!.select(); fail("Unknown-size original cannot prove the 256 kbps minimum") }
        catch (e: AppError.ExternalAccessBlocked) { assertTrue(e.stage.startsWith("soundcloud-source-quality-unavailable")) }
    }

    @Test fun `Streamrip creator original is probed before known streams and measured after transfer`() {
        val streamrip = SoundCloudFormat(SoundCloudAudio.STREAMRIP_ORIGINAL_FORMAT,
            kbps = null, original = true, lossless = false)
        val audio = SoundCloudAudio(listOf(
            SoundCloudFormat("mp3_320", 320, original = false, lossless = false),
            SoundCloudFormat("aac_256", 256, original = false, lossless = false),
            streamrip
        ), artist = "Artist", album = null, lyrics = null, artworkOriginal = false)
        val selected = audio.select()
        assertEquals(SoundCloudAudio.STREAMRIP_ORIGINAL_FORMAT, selected.id)
        assertEquals(256, selected.minimumOutputKbps)
        assertNull(selected.kbps) // The creator's raw file must be measured after transfer.
        assertEquals("mp3_320", audio.select(320).id)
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

    @Test fun `all sources below 256 are rejected and never offered as a choice`() {
        for (bitrate in listOf(128, 160, 192, 255)) {
            try {
                SoundCloudAudio.parse(root("""[{"format_id":"mp3_$bitrate","abr":$bitrate}]"""))
                fail("$bitrate kbps must be rejected")
            } catch (e: AppError.ExternalAccessBlocked) {
                assertTrue(e.stage.startsWith("soundcloud-source-quality-unavailable"))
                assertTrue(e.stage.contains("max_abr=$bitrate"))
            }
        }
    }

    @Test fun `explicit bitrate requests below 256 are rejected`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"mp3_256","abr":256}]"""))
        for (bitrate in listOf(128, 160, 192, 255)) {
            try { media.audio!!.select(bitrate); fail("Must not request $bitrate kbps") }
            catch (e: AppError.ExternalAccessBlocked) { assertTrue(e.stage.startsWith("soundcloud-source-below-minimum")) }
        }
    }
    @Test fun `source duration is retained for full-track acceptance`() {
        val media = SoundCloudAudio.parse(root("""[{"format_id":"aac_256","abr":256}]""").put("duration", 245.75))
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
