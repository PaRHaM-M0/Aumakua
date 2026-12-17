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
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusic") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Daft Punk is the reported music-search case, but its public uploads may
        // intentionally disable source downloads. Include one creator-music catalog
        // fallback to distinguish that per-track policy from a broken transfer path.
        val queries = listOf("Daft Punk", "Kevin MacLeod")
        var selected: Triple<ServiceLinks.Link, ExternalMedia, SoundCloudFormat>? = null
        var searchedCandidates = 0
        var metadataUnavailable = 0
        var extractorRefused = 0
        var downloadDisabled = 0
        var formatsMissing = 0
        var sourceQualityMissing = 0
        val sourceQualityAbrCounts = sortedMapOf<Int, Int>()
        var sourceQualityOriginals = 0
        var sourceQualityPreviewFormats = 0
        var qualityUnavailable = 0
        var missingMedia = 0
        searchLoop@ for (query in queries) {
            val result = MusicSearch.search(context, query).single { it.service == MusicSearch.Service.SOUNDCLOUD }
            assertNull("SoundCloud discovery unavailable", result.issue)
            for (track in result.tracks) {
                searchedCandidates++
                val link = ServiceLinks.parse(track.url) ?: continue
                val media = try { ExternalEngine.metadata(context, link).singleOrNull() }
                catch (e: com.aumakua.app.core.AppError.ExternalAccessBlocked) {
                    // Never mask a rate limit or verification/challenge as an ordinary
                    // per-track refusal; only try the remaining bounded candidates for
                    // common disabled-download/no-eligible-format outcomes.
                    when {
                        e.stage == "external-extractor-or-access" -> { metadataUnavailable++; extractorRefused++; continue }
                        e.stage == "download-disabled" -> { metadataUnavailable++; downloadDisabled++; continue }
                        e.stage.startsWith("soundcloud-source-quality-unavailable") -> {
                            metadataUnavailable++; sourceQualityMissing++
                            Regex("max_abr=(\\d+):originals=(\\d+):previews=(\\d+)").find(e.stage)?.let { diagnostic ->
                                val abr = diagnostic.groupValues[1].toInt()
                                sourceQualityAbrCounts[abr] = (sourceQualityAbrCounts[abr] ?: 0) + 1
                                sourceQualityOriginals += diagnostic.groupValues[2].toInt()
                                sourceQualityPreviewFormats += diagnostic.groupValues[3].toInt()
                            }
                            continue
                        }
                        e.stage == "soundcloud-formats-missing" -> { metadataUnavailable++; formatsMissing++; continue }
                        else -> throw e
                    }
                }
                catch (e: com.aumakua.app.core.AppError.NotFound) { missingMedia++; continue }
                if (media == null) { missingMedia++; continue }
                val audio = media.audio
                if (audio == null) { missingMedia++; continue }
                val format = try { audio.select(null) }
                catch (e: com.aumakua.app.core.AppError.ExternalAccessBlocked) {
                    if (e.stage == "soundcloud-source-quality-unavailable") { qualityUnavailable++; continue } else throw e
                }
                selected = Triple(link, media, format)
                break@searchLoop
            }
        }
        val candidate = selected ?: throw AssertionError(
            "No eligible SoundCloud candidate: queries=${queries.size}; searched=$searchedCandidates; " +
                "metadata_refused=$metadataUnavailable; extractor_refused=$extractorRefused; " +
                "download_disabled=$downloadDisabled; formats_missing=$formatsMissing; " +
                "source_quality_missing=$sourceQualityMissing; " +
                "quality_max_abr=${sourceQualityAbrCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" }}; " +
                "quality_originals=$sourceQualityOriginals; quality_previews=$sourceQualityPreviewFormats; " +
                "quality_unavailable=$qualityUnavailable; missing_media=$missingMedia; " +
                "required=original/lossless-or-min-${SoundCloudAudio.MIN_SOURCE_KBPS}kbps")
        val directory = java.io.File(context.cacheDir, "live-soundcloud-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        try {
            val (link, media, format) = candidate
            val file = ExternalEngine.download(context, link, media, format.kbps, directory) { }
            assertTrue("soundcloud-output-empty", file.isFile && file.length() > 0)
            com.aumakua.app.work.ExternalTransfer.validateAudio(file, format)
            val actualBitrate = com.aumakua.app.work.ExternalTransfer.actualAudioBitrate(file)
                ?: error("soundcloud-output-bitrate-unmeasurable")
            assertTrue("soundcloud-output-bitrate-below-minimum:actual=$actualBitrate", actualBitrate >=
                SoundCloudAudio.MIN_SOURCE_KBPS * 1000)
            assertTrue("soundcloud-output-bitrate-below-advertised:actual=$actualBitrate:advertised=${format.kbps}",
                format.kbps == null || actualBitrate >= format.kbps * 900)
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val sourceDuration = media.durationMs ?: error("soundcloud-source-duration-missing")
                assertTrue("soundcloud-source-track-too-short-to-distinguish-preview", sourceDuration > 60_000L)
                val durationTolerance = maxOf(3_000L, sourceDuration / 20)
                assertTrue("soundcloud-duration-shorter-than-source", duration >= sourceDuration - durationTolerance)
                assertTrue("soundcloud-duration-mismatch", kotlin.math.abs(duration - sourceDuration) <= durationTolerance)
                assertFalse("soundcloud-title-tag-missing",
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank())
                assertFalse("soundcloud-artist-tag-missing",
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST).isNullOrBlank())
                // Some providers do not advertise artwork for every track. Require an
                // embedded cover only when source metadata actually supplied one.
                if (media.thumbnail != null) assertTrue("soundcloud-artwork-tag-missing",
                    retriever.embeddedPicture?.isNotEmpty() == true)
            } finally { retriever.release() }
        } finally { directory.deleteRecursively() }
    }

    @Test fun realDeezerPreviewIsDecodedIfAdvertisedOtherwiseUnavailable() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusic") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = MusicSearch.search(context, "Daft Punk").single { it.service == MusicSearch.Service.DEEZER }
        assertNull("Deezer discovery unavailable", result.issue)
        val track = result.tracks.firstOrNull { it.previewUrl != null }
        if (track == null) {
            assertTrue("Deezer advertised previews rejected by strict CDN validation: advertised=${result.tracks.count { it.previewAdvertised }}; " +
                "hosts=${result.tracks.mapNotNull { it.previewHost }.distinct().joinToString(",").ifEmpty { "none" }}; " +
                "rejections=${result.tracks.mapNotNull { it.previewRejected }.groupingBy { it }.eachCount()}",
                result.tracks.none { it.previewAdvertised })
            assertTrue("Deezer provided no preview; full-track remains unavailable", result.tracks.isNotEmpty())
            return@runBlocking
        }
        val bytes = MusicSearch.fetchDeezerPreview(track)
        val file = java.io.File(context.cacheDir, "live-deezer-preview-${java.util.UUID.randomUUID()}.mp3")
        try {
            file.writeBytes(bytes)
            assertTrue("deezer-preview-empty", file.length() >= 4096)
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                val duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                assertTrue("deezer-preview-not-decodable", duration > 0L)
                assertTrue("deezer-preview-unexpectedly-long", duration <= 45_000L)
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(file.path)
                    assertTrue("deezer-preview-has-no-audio-track", (0 until extractor.trackCount).any {
                        extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
                    })
                } finally { extractor.release() }
            } finally { retriever.release() }
        } finally { file.delete() }
    }

    @Test fun realSearchReturnsSoundCloudAndDeezerTracksWithoutCallingPreviewFullAudio() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusic") == "true")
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
