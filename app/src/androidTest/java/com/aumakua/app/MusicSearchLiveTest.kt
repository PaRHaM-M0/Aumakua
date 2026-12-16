package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Network discovery is not proof of full-track transfer or 320 kbps availability. */
@RunWith(AndroidJUnit4::class)
class MusicSearchLiveTest {
    @Test fun realSoundCloudTrackTransferProvesFullSourceQualityDurationAndEmbeddedTags() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tracks = MusicSearch.search(context, "Daft Punk").single { it.service == MusicSearch.Service.SOUNDCLOUD }
        assertNull("SoundCloud discovery unavailable", tracks.issue)
        var selected: Triple<ServiceLinks.Link, ExternalMedia, SoundCloudFormat>? = null
        var metadataUnavailable = 0
        var qualityUnavailable = 0
        var missingMedia = 0
        for (track in tracks.tracks) {
            val link = ServiceLinks.parse(track.url) ?: continue
            val media = try { ExternalEngine.metadata(context, link).singleOrNull() }
                catch (e: com.aumakua.app.core.AppError.ExternalAccessBlocked) {
                    // Search can return legal/public metadata for tracks whose owner
                    // has disabled downloads or whose stream endpoint refuses access.
                    // Check the other bounded candidates; never mask a rate limit or
                    // a verification/challenge as an ordinary per-track refusal.
                    if (e.stage == "external-extractor-or-access" ||
                        e.stage == "soundcloud-320-source-unavailable" || e.stage == "soundcloud-formats-missing") {
                        metadataUnavailable++
                        continue
                    } else throw e
                }
                catch (e: com.aumakua.app.core.AppError.NotFound) { missingMedia++; continue }
            if (media == null) { missingMedia++; continue }
            val audio = media.audio
            if (audio == null) { missingMedia++; continue }
            val format = try { audio.select(null) }
                catch (e: com.aumakua.app.core.AppError.ExternalAccessBlocked) {
                    if (e.stage == "soundcloud-320-source-unavailable") { qualityUnavailable++; continue } else throw e
                }
            selected = Triple(link, media, format)
            break
        }
        val candidate = selected ?: throw AssertionError(
            "No eligible SoundCloud candidate: searched=${tracks.tracks.size}; metadata_refused=$metadataUnavailable; " +
                "quality_unavailable=$qualityUnavailable; missing_media=$missingMedia; " +
                "required=original/lossless-or-320kbps")
        val directory = java.io.File(context.cacheDir, "live-soundcloud-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        try {
            val (link, media, format) = candidate
            val file = ExternalEngine.download(context, link, media, format.kbps, directory) { }
            assertTrue(file.isFile && file.length() > 0)
            com.aumakua.app.work.ExternalTransfer.validateAudio(file, format)
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                assertTrue("A 30-second preview must never pass as the requested full track",
                    (retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) > 30_000L)
                assertFalse(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank())
                assertFalse(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST).isNullOrBlank())
                assertTrue("Source artwork was advertised but no embedded cover was read back",
                    retriever.embeddedPicture?.isNotEmpty() == true)
            } finally { retriever.release() }
        } finally { directory.deleteRecursively() }
    }

    @Test fun realSearchReturnsSoundCloudAndDeezerTracksWithoutCallingPreviewFullAudio() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val results = MusicSearch.search(context, "Daft Punk")
        for (service in listOf(MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.DEEZER)) {
            val result = results.single { it.service == service }
            assertNull("Discovery provider unavailable: $service", result.issue)
            assertTrue("Discovery returned no tracks: $service", result.tracks.isNotEmpty())
            assertTrue(result.tracks.size <= 5)
            assertTrue(result.tracks.all { it.title.isNotBlank() && it.url.startsWith("https://") })
        }
        assertEquals("spotify-authorization-required", results.single { it.service == MusicSearch.Service.SPOTIFY }.issue)
    }
}
