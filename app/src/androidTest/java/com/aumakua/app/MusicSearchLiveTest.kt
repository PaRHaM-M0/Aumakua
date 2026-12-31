package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
        // Search more deeply for tracks explicitly advertised as free/downloadable.
        // yt-dlp exposes a creator-authorized original as SoundCloud's `download`
        // format (no ABR); size/duration is only a filter and the downloaded audio
        // must independently meet the 256 kbps minimum. Search terms prove neither
        // permission nor quality. Search budget: 59 search results across broad and
        // quality-targeted queries plus three exact creator-documented probes; every
        // candidate still requires measured source quality before any transfer.
        val queryLimits = listOf(
            "free download" to 25, "download original" to 15,
            "Daft Punk" to 5, "Kevin MacLeod" to 5,
            "lossless download" to 3, "wav free download" to 3,
            "320kbps original" to 3,
            "https://soundcloud.com/towlivemusic/i-wont-be-your-drug-anymore-free-download" to 1,
            "https://soundcloud.com/boo-moo-shoo/ding-dong-merrily-on-high-8" to 1,
            "https://soundcloud.com/chiwaloco/006-puentes-320kbps-mp3" to 1
        )
        val eligible = mutableListOf<Triple<ServiceLinks.Link, ExternalMedia, SoundCloudFormat>>()
        var searchedCandidates = 0
        var metadataUnavailable = 0
        var extractorRefused = 0
        var downloadDisabled = 0
        var formatsMissing = 0
        var sourceQualityMissing = 0
        val sourceQualityAbrCounts = sortedMapOf<Int, Int>()
        var sourceQualityOriginals = 0
        var sourceQualityPreviewFormats = 0
        val candidateMaxAbrCounts = sortedMapOf<Int, Int>()
        var inspectedAudioCandidates = 0
        var candidatesWithOriginal = 0
        var candidatesWithEstimatedOriginal = 0
        var candidatesWithLossless = 0
        var qualityUnavailable = 0
        var missingMedia = 0
        for ((query, resultLimit) in queryLimits) {
            val tracks = ExternalEngine.searchSoundCloud(context, query, resultLimit)
            for (track in tracks) {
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
                inspectedAudioCandidates++
                val advertisedAbr = audio.formats.mapNotNull { it.selectionKbps }.maxOrNull() ?: 0
                candidateMaxAbrCounts[advertisedAbr] = (candidateMaxAbrCounts[advertisedAbr] ?: 0) + 1
                if (audio.formats.any { it.original }) candidatesWithOriginal++
                if (audio.formats.any { it.original && it.estimatedKbps != null }) candidatesWithEstimatedOriginal++
                if (audio.formats.any { it.original && it.lossless }) candidatesWithLossless++
                val format = try { audio.select() }
                catch (e: com.aumakua.app.core.AppError.ExternalAccessBlocked) {
                    if (e.stage.startsWith("soundcloud-source-quality-unavailable")) {
                        qualityUnavailable++
                        continue
                    } else throw e
                }
                eligible += Triple(link, media, format)
            }
        }
        // Inspect the entire bounded result set before choosing; never stop at the
        // first 128/256 candidate while a later 320/lossless source is listed.
        fun tier(format: SoundCloudFormat) = when {
            format.original && format.lossless -> 3
            (format.selectionKbps ?: 0) >= SoundCloudAudio.PREFERRED_SOURCE_KBPS -> 2
            (format.selectionKbps ?: 0) >= SoundCloudAudio.AUTOMATIC_FALLBACK_KBPS -> 1
            else -> 0
        }
        // No lower-tier test fallback: the live acceptance criterion is 256 kbps or better.
        val candidate = eligible.maxWithOrNull(compareBy<Triple<ServiceLinks.Link, ExternalMedia, SoundCloudFormat>>(
            { tier(it.third) }, { it.third.selectionKbps ?: 0 }))
            ?: throw AssertionError(
                "No eligible SoundCloud candidate: query_buckets=${queryLimits.size}; results_requested=${queryLimits.sumOf { it.second }}; searched=$searchedCandidates; " +
                    "metadata_refused=$metadataUnavailable; extractor_refused=$extractorRefused; " +
                    "download_disabled=$downloadDisabled; formats_missing=$formatsMissing; " +
                    "source_quality_missing=$sourceQualityMissing; " +
                    "quality_max_abr=${sourceQualityAbrCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" }}; " +
                    "quality_originals=$sourceQualityOriginals; quality_previews=$sourceQualityPreviewFormats; " +
                    "quality_unavailable=$qualityUnavailable; missing_media=$missingMedia; " +
                    "required=lossless-or-min-256kbps; sub-256=refused")
        val directory = java.io.File(context.cacheDir, "live-soundcloud-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        try {
            val (link, media, format) = candidate
            val file = ExternalEngine.download(context, link, media, format.kbps, directory) { }
            assertTrue("soundcloud-output-empty", file.isFile && file.length() > 0)
            com.aumakua.app.work.ExternalTransfer.validateAudio(file, format)
            if (!format.lossless) {
                val actualBitrate = com.aumakua.app.work.ExternalTransfer.actualAudioBitrate(file)
                    ?: error("soundcloud-output-bitrate-unmeasurable")
                val requiredBitrate = (format.minimumOutputKbps ?: format.kbps
                    ?: error("soundcloud-source-bitrate-missing")) * 1000
                assertTrue("soundcloud-output-bitrate-below-selected-tier:actual=$actualBitrate:required=$requiredBitrate",
                    actualBitrate >= requiredBitrate)
            }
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
                val outputBitrate = if (format.lossless) "lossless" else
                    "${com.aumakua.app.work.ExternalTransfer.actualAudioBitrate(file)?.div(1000) ?: 0}kbps"
                val sourceTier = when {
                    format.lossless -> "original-lossless"
                    format.original && format.kbps == null ->
                        "original-estimated-${format.estimatedKbps}kbps-verify-min=${format.minimumOutputKbps}kbps"
                    else -> "${format.kbps}kbps"
                }
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                    putString("stream", "SoundCloud transfer validated: tier=$sourceTier output=$outputBitrate; " +
                        "minimum_source_kbps=${SoundCloudAudio.MIN_ACCEPTED_SOURCE_KBPS}; candidates=$searchedCandidates eligible=${eligible.size}; " +
                        "metadata_refused=$metadataUnavailable extractor_refused=$extractorRefused " +
                        "download_disabled=$downloadDisabled formats_missing=$formatsMissing " +
                        "source_quality_missing=$sourceQualityMissing quality_unavailable=$qualityUnavailable " +
                        "metadata_quality_max_abr=${sourceQualityAbrCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" }} " +
                        "audio_candidates=$inspectedAudioCandidates candidate_max_abr_or_estimate=${candidateMaxAbrCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" }} " +
                        "candidates_with_original=$candidatesWithOriginal candidates_with_estimated_original=$candidatesWithEstimatedOriginal " +
                        "candidates_with_lossless=$candidatesWithLossless " +
                        "metadata_quality_originals=$sourceQualityOriginals metadata_quality_previews=$sourceQualityPreviewFormats; " +
                        "source_duration_ms=$sourceDuration " +
                        "output_duration_ms=$duration; decoded=true tags=true")
                })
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
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Deezer preview unavailable: advertised=0; tracks=${result.tracks.size}; full_track=false")
            })
            return@runBlocking
        }
        val bytes = MusicSearch.fetchDeezerPreview(track)
        val file = java.io.File(context.cacheDir, "live-deezer-preview-${java.util.UUID.randomUUID()}.mp3")
        try {
            file.writeBytes(bytes)
            assertTrue("deezer-preview-empty", file.length() >= 4096)
            var duration = 0L
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                duration = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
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
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "Deezer preview validated: bytes=${file.length()} duration_ms=$duration; " +
                    "audio_track=true full_track=false")
            })
        } finally { file.delete() }
    }

    @Test fun realYouTubeMusicLinkReturnsMetadataFromPublicOEmbed() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveMusic") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusicMetadata") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = MusicSearch.search(context, "https://music.youtube.com/watch?v=dQw4w9WgXcQ")
            .single { it.service == MusicSearch.Service.YOUTUBE_MUSIC }
        assertNull("YouTube Music oEmbed metadata unavailable", result.issue)
        val track = result.tracks.single()
        assertEquals(MusicSearch.Service.YOUTUBE_MUSIC, track.service)
        assertTrue("YouTube Music title missing", track.title.isNotBlank())
        assertTrue("YouTube Music channel/creator missing", track.artist.isNotBlank())
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", track.url)
        val cover = track.cover ?: error("YouTube Music artwork missing from public oEmbed")
        val coverUri = java.net.URI(cover)
        assertTrue("Untrusted YouTube thumbnail host", coverUri.scheme == "https" &&
            coverUri.host == "i.ytimg.com" && coverUri.userInfo == null && coverUri.port in listOf(-1, 443))
        assertTrue("YouTube Music metadata source evidence missing", track.metadataSources.keys.containsAll(setOf("title", "artist", "cover")))
        val artwork = java.io.File.createTempFile("live-youtube-music-artwork-", ".img", context.cacheDir)
        var artworkDimensions = "unavailable"
        try {
            withContext(Dispatchers.IO) {
                ResumableFile.download(
                    Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build(),
                    cover, artwork,
                    headers = mapOf("User-Agent" to Http.WEB_USER_AGENT),
                    acceptContentType = { it?.startsWith("image/") == true },
                    progress = { bytes, _ -> check(bytes in 0..20_000_000L) }
                )
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(artwork.path, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0) { "YouTube Music artwork did not decode" }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val bitmap = android.graphics.BitmapFactory.decodeFile(artwork.path,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("YouTube Music artwork pixel decode failed")
            try { artworkDimensions = "${bitmap.width}x${bitmap.height}" } finally { bitmap.recycle() }
            StageTwoEvidence.report("YouTube Music artwork: transferred_decoded=true; bytes=${artwork.length()}; dimensions=$artworkDimensions; image_only=true; audio_fetched=false")
        } finally { artwork.delete() }
        StageTwoEvidence.report("YouTube Music metadata: title=${track.title.isNotBlank()} source=${track.metadataSources["title"]}; creator=${track.artist.isNotBlank()} source=${track.metadataSources["artist"]}; thumbnail=present source=${track.metadataSources["cover"]}; audio/media URL not fetched")
    }

    @Test fun realSearchReturnsSoundCloudAndDeezerTracksAndSpotifyLinkRequiresAuthorization() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusic") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveMusicMetadata") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val results = MusicSearch.search(context, "Daft Punk")
        val acceptanceFailures = mutableListOf<String>()
        for (service in listOf(MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.DEEZER)) {
            val result = results.single { it.service == service }
            val coverHosts = result.tracks.mapNotNull { track -> track.cover?.let { cover ->
                runCatching { java.net.URI(cover).host }.getOrNull() ?: "invalid-url"
            } }.distinct()
            StageTwoEvidence.report("$service metadata observed: issue=${result.issue ?: "none"}; tracks=${result.tracks.size}; title_missing=${result.tracks.count { it.title.isBlank() }}; creator_missing=${result.tracks.count { it.artist.isBlank() }}; cover_present=${result.tracks.count { it.cover != null }}; cover_hosts=${coverHosts.ifEmpty { listOf("none") }.joinToString(",")}; no audio fetched")
            if (result.issue != null) acceptanceFailures += "$service unavailable=${result.issue}"
            if (result.tracks.isEmpty()) acceptanceFailures += "$service returned no tracks"
            if (result.tracks.size > 5) acceptanceFailures += "$service exceeded result cap=${result.tracks.size}"
            if (!result.tracks.all { it.title.isNotBlank() && it.url.startsWith("https://") })
                acceptanceFailures += "$service title-or-https-url-missing"
            if (service == MusicSearch.Service.DEEZER) {
                if (!result.tracks.all { it.artist.isNotBlank() })
                    acceptanceFailures += "Deezer artist enrichment incomplete=${result.tracks.count { it.artist.isBlank() }}/${result.tracks.size}"
                if (!result.tracks.all { it.cover != null })
                    acceptanceFailures += "DEEZER artwork enrichment incomplete=${result.tracks.count { it.cover == null }}/${result.tracks.size}"
            }
            val allCoversTrusted = result.tracks.all {
                it.cover != null && it.cover.startsWith("https://") && when (service) {
                    MusicSearch.Service.DEEZER -> java.net.URI(it.cover).host.orEmpty().endsWith(".dzcdn.net")
                    MusicSearch.Service.SOUNDCLOUD -> java.net.URI(it.cover).host.orEmpty().let { host ->
                        host.endsWith(".soundcloud.com") || host.endsWith(".sndcdn.com") || host.endsWith(".scdn.co")
                    }
                    else -> false
                }
            }
            if (!allCoversTrusted) acceptanceFailures += "$service returned missing or untrusted image URL hosts=$coverHosts"
            var artworkDecoded = 0
            var artworkBytes = 0L
            val artworkDimensions = mutableSetOf<String>()
            for ((index, track) in result.tracks.withIndex()) {
                val cover = track.cover ?: continue
                val hostAllowed = runCatching {
                    val uri = java.net.URI(cover)
                    uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
                        when (service) {
                            MusicSearch.Service.DEEZER -> uri.host.orEmpty().endsWith(".dzcdn.net")
                            MusicSearch.Service.SOUNDCLOUD -> uri.host.orEmpty().let { host ->
                                host.endsWith(".soundcloud.com") || host.endsWith(".sndcdn.com") || host.endsWith(".scdn.co")
                            }
                            else -> false
                        }
                }.getOrDefault(false)
                if (!hostAllowed) continue
                val imageFile = java.io.File.createTempFile("live-artwork-$index-", ".img", context.cacheDir)
                try {
                    withContext(Dispatchers.IO) {
                        ResumableFile.download(
                            Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build(),
                            cover, imageFile,
                            headers = mapOf("User-Agent" to Http.WEB_USER_AGENT),
                            acceptContentType = { it?.startsWith("image/") == true },
                            progress = { bytes, _ -> check(bytes in 0..20_000_000L) }
                        )
                    }
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(imageFile.path, bounds)
                    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Artwork did not decode as an image" }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
                    val bitmap = android.graphics.BitmapFactory.decodeFile(imageFile.path,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: error("Artwork pixel decode failed")
                    try {
                        check(bitmap.width > 0 && bitmap.height > 0)
                        artworkDimensions += "${bitmap.width}x${bitmap.height}"
                        artworkDecoded++
                        artworkBytes += imageFile.length()
                    } finally { bitmap.recycle() }
                } catch (_: Exception) {
                    acceptanceFailures += "$service artwork transfer/decode failed at result=$index"
                } finally { imageFile.delete() }
            }
            if (artworkDecoded != result.tracks.size)
                acceptanceFailures += "$service artwork decode incomplete=$artworkDecoded/${result.tracks.size}"
            StageTwoEvidence.report("$service artwork: transferred_decoded=$artworkDecoded/${result.tracks.size}; bytes=$artworkBytes; dimensions=${artworkDimensions.size}; image_only=true; audio_fetched=false")
            val titleSources = result.tracks.mapNotNull { it.metadataSources["title"] }.distinct().joinToString(",").take(240).ifBlank { "unknown" }
            val creatorSources = result.tracks.mapNotNull { it.metadataSources["artist"] }.distinct().joinToString(",").take(240).ifBlank { "unknown" }
            val coverSources = result.tracks.mapNotNull { it.metadataSources["cover"] }.distinct().joinToString(",").take(240).ifBlank { "unknown" }
            if (!result.tracks.all { it.metadataSources.keys.containsAll(setOf("title", "artist", "cover")) })
                acceptanceFailures += "$service metadata source evidence missing"
            StageTwoEvidence.report("$service metadata: issue=${result.issue ?: "none"}; title_present=${result.tracks.count { it.title.isNotBlank() }}/${result.tracks.size} source=$titleSources; creator_present=${result.tracks.count { it.artist.isNotBlank() }}/${result.tracks.size} source=$creatorSources; cover_present=${result.tracks.count { it.cover != null }}/${result.tracks.size} source=$coverSources hosts=${coverHosts.ifEmpty { listOf("none") }.joinToString(",")}; no audio fetched")
        }
        val spotify = MusicSearch.search(context,
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC").single()
        assertEquals(MusicSearch.Service.SPOTIFY, spotify.service)
        assertEquals("spotify-authorization-required", spotify.issue)
        assertTrue("Spotify metadata must not be fabricated without authorization", spotify.tracks.isEmpty())
        StageTwoEvidence.report("Spotify metadata: title/creator/cover unavailable; source=none; reason=spotify-authorization-required; fabricated=false")
        assertTrue("Live discovery acceptance failed: ${acceptanceFailures.joinToString(";")}", acceptanceFailures.isEmpty())
    }
}
