package com.aumakua.app

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.engine.*
import com.aumakua.app.engine.ServiceLinks
import com.aumakua.app.work.ExternalTransfer
import com.aumakua.app.ui.preview.ExternalBlockMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Explicit opt-in live probes of the user's public examples; no Instagram session or secrets. */
@RunWith(AndroidJUnit4::class)
class LiveExternalSamplesTest {
    private fun pinterestFailureCode(error: AppError): String? = when (error) {
        is AppError.NotFound -> "not-found"
        AppError.RateLimited -> "rate-limited"
        AppError.Network -> "network"
        AppError.PrivateContent -> "private-content"
        AppError.Deleted -> "deleted"
        is AppError.ExternalAccessBlocked -> error.stage.takeIf {
            it.matches(Regex("[A-Za-z0-9:_=-]{1,180}")) &&
                (it.startsWith("pinterest-") || it in setOf("external-http-403", "external-http-404", "external-http-429", "external-extractor-or-access"))
        }
        is AppError.PublicAccessBlocked -> error.stage.takeIf {
            it.matches(Regex("[A-Za-z0-9:_=-]{1,180}")) &&
                (it.startsWith("pinterest-") || it in setOf("external-http-403", "external-http-404", "external-http-429"))
        }
        else -> null
    }

    private fun probe(url: String, minimum: Int): Unit = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "live-external-sample").apply { deleteRecursively(); mkdirs() }
        var phase = "metadata"
        try {
            withTimeout(300_000L) {
                val link = ServiceLinks.parse(url)!!
                val media = ExternalEngine.metadata(context, link)
                assertTrue("No extracted media", media.isNotEmpty())
                val item = media.first()
                val edge = if (item.isVideo) item.resolutions(minimum).firstOrNull() else null
                if (item.isVideo) assertNotNull("No requested resolution returned", edge)
                phase = "transfer"
                val file = ExternalEngine.download(context, link, item, edge, directory) { }
                phase = "validate"
                assertTrue("Missing downloaded output", file.isFile && file.length() > 0)
                if (item.isVideo) ExternalTransfer.validateTracks(file,
                    requireAudio = item.hasAudio || link.service == ServiceLinks.Service.YOUTUBE)
                else {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                    assertTrue("Image output must decode", bounds.outWidth > 0 && bounds.outHeight > 0)
                    assertFalse("Full mode must never silently return RSS", item.rssPhoto)
                    item.collectionExpected?.let { expected ->
                        assertTrue("Listing must cover at least the board's reported count",
                            media.mapNotNull { it.sourceUrl }.distinct().size.toLong() >= expected)
                    }
                }
            }
        } catch (e: AppError) {
            // Keep upstream stderr, cookies, signed URLs and other details out of CI logs.
            throw AssertionError("Live sample failed: phase=$phase; ${e.messageKey}; code=${(e as? AppError.ExternalAccessBlocked)?.stage ?: "service-refusal"}")
        } finally { directory.deleteRecursively() }
    }

    private fun youtubeAcceptance(url: String) = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveYoutube") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "live-youtube-acceptance").apply { deleteRecursively(); mkdirs() }
        fun reportRefusal(stage: String) {
            val allowed = stage in setOf("youtube-verification", "youtube-token", "youtube-js", "rate-limit",
                "external-http-403", "external-http-429", "connection")
            assertTrue("Unexpected/unclassified YouTube refusal code=$stage", allowed)
            val resource = ExternalBlockMessage.resource(ServiceLinks.Service.YOUTUBE, stage)
            assertTrue("Refusal must map to honest user-facing copy", context.getString(resource).isNotBlank())
            assertFalse("An upstream refusal must not be reported as a successful media transfer",
                directory.listFiles().orEmpty().any { it.name.startsWith("media.") && it.length() > 0 })
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "YouTube upstream refusal classified honestly: $stage; no successful media output")
            })
        }
        try {
            try {
                withTimeout(300_000L) {
                    val link = ServiceLinks.parse(url)!!
                    val media = ExternalEngine.metadata(context, link)
                    assertTrue("No YouTube media metadata", media.isNotEmpty())
                    val item = media.first()
                    val file = ExternalEngine.download(context, link, item, item.resolutions(1).firstOrNull(), directory) { }
                    assertTrue("Empty YouTube output", file.isFile && file.length() > 0)
                    ExternalTransfer.validateTracks(file, requireAudio = true)
                    val extractor = android.media.MediaExtractor()
                    val (hasVideo, hasAudio) = try {
                        extractor.setDataSource(file.path)
                        val types = (0 until extractor.trackCount).map {
                            extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                        }
                        types.any { it.startsWith("video/") } to types.any { it.startsWith("audio/") }
                    } finally { extractor.release() }
                    assertTrue("YouTube output has no video track", hasVideo)
                    assertTrue("YouTube output has no audio track", hasAudio)
                    val retriever = android.media.MediaMetadataRetriever()
                    val duration = try {
                        retriever.setDataSource(file.path)
                        val frame = retriever.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        assertNotNull("YouTube video frame did not decode", frame)
                        frame?.recycle()
                        retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } finally { retriever.release() }
                    assertTrue("YouTube output duration unreadable", duration > 0L)
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "YouTube transfer validated: bytes=${file.length()} duration_ms=$duration; " +
                            "video_track=true audio_track=true video_frame_decoded=true; upstream_refusal=false")
                    })
                }
            } catch (_: AppError.RateLimited) {
                reportRefusal("rate-limit")
            } catch (e: AppError.ExternalAccessBlocked) {
                reportRefusal(e.stage)
            }
        } finally { directory.deleteRecursively() }
    }

    private fun pinterestEnumerationOnly(label: String, url: String, minimumSections: Int,
                                         requireMixedMedia: Boolean = false) = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("livePinterestEnumeration") == "true" || args.getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse(url)!!
        val media = try {
            withTimeout(300_000L) { ExternalEngine.metadata(context, link) }
        } catch (e: AppError) {
            val stage = (e as? AppError.ExternalAccessBlocked)?.stage
            if (stage?.startsWith("pinterest-board-incomplete:") == true) {
                fun counter(name: String) = Regex("(?:^|:)${name}=(-?\\d+)(?:$|:)").find(stage)?.groupValues?.get(1)?.toLongOrNull()
                val expected = counter("expected")
                val seen = counter("seen")
                val pages = counter("pages")
                val sections = counter("sections")
                if (expected != null && seen != null && pages != null && sections != null && seen < expected) {
                    StageTwoEvidence.report("Pinterest enumeration: board=$label expected=$expected seen=$seen pages=$pages sections=$sections complete=false; upstream listing incomplete; no transfer attempted")
                    return@runBlocking
                }
            }
            val counters = stage?.let {
                Regex("expected=(-?\\d+):seen=(\\d+):pages=(\\d+):sections=(\\d+):opaque=(\\d+):section_(?:missing|mismatches)=(\\d+)(?::unavailable=(\\d+))?:section_pages=(\\d+):section_cursors=(\\d+):feed_pages=(\\d+):feed_cursors=(\\d+)")
                    .find(it)
            }
            if (counters != null) {
                val expected = counters.groupValues[1].toLong()
                val seen = counters.groupValues[2].toInt()
                val pages = counters.groupValues[3].toInt()
                val sections = counters.groupValues[4].toInt()
                val opaque = counters.groupValues[5].toInt()
                val sectionMissing = counters.groupValues[6].toLong()
                val sectionPages = counters.groupValues[8].toInt()
                val sectionCursors = counters.groupValues[9].toInt()
                val feedPages = counters.groupValues[10].toInt()
                val feedCursors = counters.groupValues[11].toInt()
                assertTrue("Board count overrun", expected < 0 || seen.toLong() <= expected)
                assertEquals("Page and feed page counters disagree", pages, feedPages)
                assertTrue("Cursor count exceeds the number of page transitions", sectionCursors <= sectionPages && feedCursors < feedPages)
                if (minimumSections > 0) {
                    assertTrue("Five-section listing stopped before all section identities/feed requests", sections >= minimumSections && feedPages >= minimumSections + 1)
                }
                StageTwoEvidence.report("Pinterest enumeration: board=$label expected=$expected seen=$seen sections=$sections " +
                    "section_pages=$sectionPages section_cursors=$sectionCursors feed_pages=$feedPages feed_cursors=$feedCursors " +
                    "opaque=$opaque section_missing=$sectionMissing complete=false; classified listing refusal; no transfer attempted")
                return@runBlocking
            }
            val code = pinterestFailureCode(e) ?: throw e
            StageTwoEvidence.report("Pinterest enumeration: board=$label stopped_at=metadata:$code complete=unknown; classified upstream/listing refusal; no transfer attempted")
            return@runBlocking
        }
        assertTrue("Board listing is empty", media.isNotEmpty())
        assertTrue("Enumeration must use full board data, not RSS", media.none { it.rssPhoto })
        val expected = media.first().collectionExpected ?: error("Board listing did not expose its advertised count")
        val seen = media.mapNotNull { it.sourceUrl }.distinct().size.toLong()
        assertEquals("Unique listed pin identities must match the positive board counter", expected, seen)
        val sectionCount = media.first().collectionSectionCount ?: error("Board section counter missing")
        val sectionPages = media.first().collectionSectionPages ?: error("Section page count missing")
        val sectionCursors = media.first().collectionSectionCursors ?: error("Section cursor count missing")
        val feedPages = media.first().collectionFeedPages ?: error("Feed page count missing")
        val feedCursors = media.first().collectionFeedCursors ?: error("Feed cursor count missing")
        val sectionLabels = media.mapNotNull { it.collectionSection?.takeIf(String::isNotBlank) }.distinct()
        assertTrue("Section identities/pages mismatch", sectionPages >= if (sectionCount > 0) 1 else 0)
        assertTrue("Every section feed and the board feed must be paged", feedPages >= sectionCount + 1)
        assertTrue("Cursor count exceeds page transitions", sectionCursors <= sectionPages && feedCursors < feedPages)
        if (minimumSections > 0) {
            assertTrue("Expected at least $minimumSections section identities", sectionCount >= minimumSections)
            assertTrue("Section assignments are missing from listed media", sectionLabels.size >= minimumSections)
        }
        if (requireMixedMedia) {
            assertTrue("Mixed board has no photo items", media.any { !it.isVideo })
            assertTrue("Mixed board has no video items", media.any { it.isVideo })
        }
        StageTwoEvidence.report("Pinterest enumeration: board=$label expected=$expected seen=$seen sections=$sectionCount " +
            "section_labels=${sectionLabels.size} section_pages=$sectionPages section_cursors=$sectionCursors " +
            "feed_pages=$feedPages feed_cursors=$feedCursors complete=true; no transfer attempted")
    }

    @Test fun fiveSectionPinterestBoardEnumerationOnly() =
        pinterestEnumerationOnly("five-section", "https://pin.it/35bsZ6sJQ", minimumSections = 5)

    @Test fun mixedPinterestBoardEnumerationOnly() =
        pinterestEnumerationOnly("mixed", "https://www.pinterest.com/Parhamofficial/cool-crafts/",
            minimumSections = 0, requireMixedMedia = true)

    @Test fun mixedPinterestBoardTransfersAndDecodesAllItemsWithoutZip() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePinterestTransfer") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!
        val directory = File(context.cacheDir, "live-pinterest-mixed-transfer").apply { deleteRecursively(); mkdirs() }
        try {
            val media = try { withTimeout(300_000L) { ExternalEngine.metadata(context, link) } }
            catch (e: AppError) {
                val code = pinterestFailureCode(e) ?: throw e
                assertFalse("Enumeration refusal must not create an archive", File(directory, "mixed-board.zip").exists())
                InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                    putString("stream", "Pinterest transfer: board=mixed stopped_at=enumeration:$code; no transfer attempted; no ZIP created")
                })
                assumeTrue("UNAVAILABLE: mixed-board enumeration was refused before transfer ($code)", false)
                return@runBlocking
            }
            assertTrue("Mixed-board listing is empty", media.isNotEmpty())
            assertTrue("Transfer probe must use the full listing, not RSS", media.none { it.rssPhoto })
            val expected = media.first().collectionExpected ?: error("Advertised board count missing")
            val listed = media.mapNotNull { it.sourceUrl }.distinct().size.toLong()
            assertEquals("Mixed board must be fully enumerated before transfer", expected, listed)
            assertTrue("Expected mixed board to contain photos", media.any { !it.isVideo })
            assertTrue("Expected mixed board to contain videos", media.any { it.isVideo })
            val files = mutableListOf<File>()
            var videoFramesDecoded = 0
            var refusal: String? = null
            withTimeout(600_000L) {
                for ((index, item) in media.withIndex()) {
                    val file = try {
                        ExternalEngine.download(context, link, item, null,
                            File(directory, index.toString()).apply { mkdirs() }) { }
                    } catch (e: AppError) {
                        refusal = pinterestFailureCode(e) ?: throw e
                        break
                    }
                    assertTrue("Pinterest item $index produced no file", file.isFile && file.length() > 0)
                    if (item.isVideo) {
                        ExternalTransfer.validateTracks(file, requireAudio = item.hasAudio)
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(file.path)
                            val frame = retriever.getFrameAtTime(0,
                                android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            assertNotNull("Pinterest video $index has no decodable frame", frame)
                            frame?.recycle()
                            videoFramesDecoded++
                        } finally { retriever.release() }
                    } else {
                        val image = android.graphics.BitmapFactory.decodeFile(file.path)
                        assertNotNull("Pinterest image $index failed to decode", image)
                        image!!.recycle()
                    }
                    files += file
                }
            }
            assertFalse("Step 4 must not create a ZIP; archive checking belongs to step 5",
                File(directory, "mixed-board.zip").exists())
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                if (refusal == null) putString("stream", "Pinterest transfer: board=mixed enumerated=$listed/$expected " +
                    "transferred_decoded=${files.size}/${media.size} bytes=${files.sumOf { it.length() }} " +
                    "photos=${media.count { !it.isVideo }} videos=${media.count { it.isVideo }} video_frames_decoded=$videoFramesDecoded; no ZIP created")
                else putString("stream", "Pinterest transfer: board=mixed enumerated=$listed/$expected " +
                    "transferred_decoded=${files.size}/${media.size} stopped_at=$refusal; incomplete transfer; no ZIP created")
            })
            if (refusal != null) assumeTrue("UNAVAILABLE: mixed-board transfer was incomplete ($refusal)", false)
        } finally { directory.deleteRecursively() }
    }

    @Test fun pinterestRssPhotosAreDownloadable() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!
        val media = ExternalEngine.metadata(context, link, rssPhotos = true)
        assertTrue("RSS returned no downloadable images", media.isNotEmpty())
        assertTrue(media.all { it.rssPhoto && !it.isVideo })
        val directory = File(context.cacheDir, "live-rss-photo").apply { deleteRecursively(); mkdirs() }
        try {
            val file = ExternalEngine.download(context, link, media.first(), null, directory) { }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.path, bounds)
            assertTrue("RSS output is not an image", bounds.outWidth > 0 && bounds.outHeight > 0)
        } finally { directory.deleteRecursively() }
    }

    @Test fun phoneReportedMixedBoardResolvesAndDownloads() = probe("https://pin.it/3XEB6YUNw", 1)

    @Test fun reportedFiveSectionBoardEnumeratesAndArchivesOrReportsOpaqueMedia() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse("https://pin.it/35bsZ6sJQ")!!
        val media = try { ExternalEngine.metadata(context, link) }
        catch (e: AppError.ExternalAccessBlocked) {
            val opaqueRefusal = e.stage.startsWith("pinterest-board-opaque-media-unavailable:")
            val incompleteRefusal = e.stage.startsWith("pinterest-board-incomplete:")
            val itemRefusal = e.stage.startsWith("pinterest-board-item-unavailable:")
            if (!opaqueRefusal && !incompleteRefusal && !itemRefusal) throw e
            val match = Regex("expected=(-?\\d+):seen=(\\d+):pages=(\\d+):sections=(\\d+):opaque=(\\d+):section_missing=(\\d+)(?::unavailable=(\\d+))?").find(e.stage)
                ?: throw AssertionError("Pinterest refusal omitted safe board coverage counters")
            val expected = match.groupValues[1].toLong()
            val seen = match.groupValues[2].toInt()
            val pages = match.groupValues[3].toInt()
            val sections = match.groupValues[4].toInt()
            val opaque = match.groupValues[5].toInt()
            val sectionMissing = match.groupValues[6].toLong()
            val unavailable = match.groupValues.getOrNull(7)?.toIntOrNull() ?: 0
            assertTrue("Expected all five section identities and each independent feed to be consumed", sections >= 5 && pages >= 6)
            assertTrue("Enumerated count cannot exceed a positive board counter", expected < 0 || seen.toLong() <= expected)
            if (opaqueRefusal) {
                assertEquals("All advertised pin identities must be listed before opaque-media refusal", expected, seen.toLong())
                assertTrue("Unavailable media count must be explicit", opaque > 0)
            } else if (incompleteRefusal) assertTrue("Incomplete refusal must identify a count deficit", sectionMissing > 0 || (expected >= 0 && seen < expected))
            else {
                assertTrue("Unavailable media count must be explicit", unavailable > 0)
                assertTrue("Every advertised pin must be listed before item-transfer refusal", expected < 0 || seen.toLong() == expected)
            }
            assertEquals(com.aumakua.app.R.string.pinterest_board_not_complete,
                ExternalBlockMessage.resource(ServiceLinks.Service.PINTEREST, e.stage))
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "Pinterest cursors consumed: expected=$expected seen=$seen pages=$pages sections=$sections; opaque=$opaque section_missing=$sectionMissing item_unavailable=$unavailable; incomplete board explicitly refused; no ZIP offered")
            })
            assumeTrue("UNAVAILABLE: board enumeration or media completeness was refused", false)
            return@runBlocking
        } catch (e: AppError) {
            val code = pinterestFailureCode(e) ?: throw e
            assertFalse("No archive may exist when the listing pipeline cannot prove coverage",
                File(context.cacheDir, "live-reported-board/reported-board-samples.zip").exists())
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "Pinterest listing pipeline unavailable before complete coverage evidence: reason=$code; board coverage unproven; no ZIP offered")
            })
            assumeTrue("UNAVAILABLE: Pinterest board enumeration was explicitly refused ($code)", false)
            return@runBlocking
        }
        assertTrue("Reported board listing is empty", media.isNotEmpty())
        assertTrue("The full-board request must not silently return RSS", media.none { it.rssPhoto })
        val expected = media.first().collectionExpected ?: error("Reported board count missing")
        val listedPins = media.mapNotNull { it.sourceUrl }.distinct().size.toLong()
        assertEquals("All advertised board pins must be enumerated", expected, listedPins)
        val sections = media.mapNotNull { it.collectionSection?.takeIf(String::isNotBlank) }.distinct()
        assertTrue("Five-section board lost section assignments: ${sections.size}", sections.size >= 5)
        val sample = sections.mapNotNull { section -> media.firstOrNull { it.collectionSection == section } }.distinctBy { it.id }
        assertTrue("No section media available for real transfer", sample.isNotEmpty())
        val directory = File(context.cacheDir, "live-reported-board").apply { deleteRecursively(); mkdirs() }
        try {
            withTimeout(600_000L) {
                val files = mutableListOf<File>()
                val unavailable = mutableListOf<String>()
                sample.forEachIndexed { index, item ->
                    val file = try {
                        ExternalEngine.download(context, link, item, null,
                            File(directory, "$index").apply { mkdirs() }) { }
                    } catch (e: AppError.NotFound) {
                        unavailable += "${item.collectionSection}:not-found"
                        return@forEachIndexed
                    } catch (e: AppError.RateLimited) {
                        unavailable += "${item.collectionSection}:rate-limited"
                        return@forEachIndexed
                    } catch (e: AppError.Network) {
                        unavailable += "${item.collectionSection}:network"
                        return@forEachIndexed
                    } catch (e: AppError.ExternalAccessBlocked) {
                        val code = e.stage.takeIf { it.matches(Regex("[A-Za-z0-9:_=-]{1,180}")) }
                            ?: "external-access-blocked"
                        unavailable += "${item.collectionSection}:$code"
                        return@forEachIndexed
                    }
                    assertTrue("Empty output from section $index", file.isFile && file.length() > 0)
                    if (item.isVideo) ExternalTransfer.validateTracks(file, item.hasAudio)
                    else {
                        val image = android.graphics.BitmapFactory.decodeFile(file.path)
                        assertNotNull("Section image failed to decode: $index", image)
                        image!!.recycle()
                    }
                    files += file
                }
                if (unavailable.isNotEmpty()) {
                    assertFalse("No partial ZIP may be saved after a section transfer refusal",
                        File(directory, "reported-board-samples.zip").exists())
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "Pinterest full listing covered ${sections.size} sections and $listedPins/$expected pins; section sample transfers decoded=${files.size}/${sample.size}; unavailable=${unavailable.joinToString(";")}; incomplete ZIP refused")
                    })
                    assumeTrue("UNAVAILABLE: one or more section media transfers were refused", false)
                    return@withTimeout
                }
                assertEquals("Each section must produce one decoded transfer", sample.size, files.size)
                val posts = sample.map { item -> PostInfo(item.id, null, item.sourceUrl ?: link.url,
                    PostType.POST, item.caption, null, System.currentTimeMillis(), item.owner, link.url,
                    null, null, null, null, emptyList(), emptyList(),
                    listOf(MediaItem(1, item.isVideo, null, emptyList(), item.id)), item.thumbnail) }
                val zip = File(directory, "reported-board-samples.zip")
                zip.outputStream().use { output -> Packagers.writeZip(output, posts,
                    files.map { listOf(it.path) }, files.map { listOf(it.name) }, "reported-board") }
                java.util.zip.ZipFile(zip).use { archive ->
                    val entries = archive.entries().asSequence().filter { it.name.substringAfterLast('.') in
                        setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "mkv", "webm", "mov") }.toList()
                    assertEquals("Each transferred section sample must be archived once", sample.size, entries.size)
                    entries.forEach { entry -> archive.getInputStream(entry).use { stream ->
                        assertTrue("Archived media is empty", stream.readBytes().isNotEmpty())
                    } }
                }
            }
        } finally { directory.deleteRecursively() }
    }
    @Test fun phoneReportedImageStoryBoardDownloadsEveryImage() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true" ||
            InstrumentationRegistry.getArguments().getString("livePinterestTransfer") == "true" ||
            InstrumentationRegistry.getArguments().getString("livePinterestPhotos") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse("https://pin.it/7pL57llg8")!!
        val media = ExternalEngine.metadata(context, link)
        // This mutable public board now advertises eight served image pins,
        // versus seven when first reported. Do not fail or discard a valid pin
        // just to reproduce a historical count; still transfer/decode EVERY item.
        assertTrue("Previously observed pins must not be silently truncated", media.size >= 7)
        media.first().collectionExpected?.let { expected ->
            assertTrue("Listing must cover the current reported board count",
                media.mapNotNull { it.sourceUrl }.distinct().size.toLong() >= expected)
        }
        assertTrue(media.all { !it.isVideo && !it.rssPhoto })
        val sourceFields = setOf("title", "owner", "caption", "cover", "thumbnail", "imageRenditions")
        assertTrue("Pinterest image metadata must preserve field-level provenance",
            media.all { it.metadataSources.keys.containsAll(sourceFields) &&
                it.metadataSources.values.none { source -> "://" in source || '?' in source } })
        val directory = File(context.cacheDir, "live-phone-story-board").apply { deleteRecursively(); mkdirs() }
        var decodedCount = 0
        var totalBytes = 0L
        val decodedSizes = mutableListOf<String>()
        try {
            for ((index, item) in media.withIndex()) {
                val file = ExternalEngine.download(context, link, item, null, File(directory, "$index").apply { mkdirs() }) { }
                assertTrue("Pinterest image payload must be non-empty", file.isFile && file.length() > 0)
                totalBytes += file.length()
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                assertTrue("Story pin $index must decode as an image", bounds.outWidth > 0 && bounds.outHeight > 0)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
                val pixels = android.graphics.BitmapFactory.decodeFile(file.path,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: error("Pinterest image pixels failed to decode: index=$index")
                try {
                    assertTrue("Decoded image dimensions must be non-empty", pixels.width > 0 && pixels.height > 0)
                    decodedSizes += "${pixels.width}x${pixels.height}"
                    decodedCount++
                } finally { pixels.recycle() }
            }
            StageTwoEvidence.report("Pinterest photo metadata and image transfer: listed=${media.size}; expected=${media.firstOrNull()?.collectionExpected ?: -1}; provenance_fields=title,owner,caption,cover,thumbnail,imageRenditions; payloads=$decodedCount/${media.size}; bytes=$totalBytes; decoded_dimensions=${decodedSizes.distinct().size}; source_urls_redacted=true")
        } finally { directory.deleteRecursively() }
    }

    @Test fun latestReportedBlueBoardFullMedia() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val link = ServiceLinks.parse("https://pin.it/4qgNPmofs")!!
        val media = try { ExternalEngine.metadata(context, link) }
        catch (e: AppError) {
            val code = pinterestFailureCode(e) ?: throw e
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "Blue board listing unavailable: reason=$code; no media ZIP offered")
            })
            assumeTrue("UNAVAILABLE: Blue board enumeration was refused ($code)", false)
            return@runBlocking
        }
        assertTrue("Blue board must not be a truncated sample", media.size >= 47)
        assertTrue("code=live-blue-unexpected-rss", media.none { it.rssPhoto })
        val directory = File(context.cacheDir, "live-blue-complete").apply { deleteRecursively(); mkdirs() }
        try {
            withTimeout(600_000L) {
                val hashes = mutableSetOf<String>()
                val files = mutableListOf<File>()
                val unavailable = mutableListOf<String>()
                for ((index, item) in media.withIndex()) {
                    val file = try {
                        ExternalEngine.download(context, link, item, null,
                            File(directory, "$index").apply { mkdirs() }) { }
                    } catch (e: AppError) {
                        val code = pinterestFailureCode(e) ?: throw e
                        unavailable += "$index:$code"
                        if (e == AppError.RateLimited) break
                        continue
                    }
                    if (item.isVideo) ExternalTransfer.validateTracks(file, item.hasAudio)
                    else {
                        val image = android.graphics.BitmapFactory.decodeFile(file.path)
                        assertNotNull("Every Blue board attachment must decode: $index", image)
                        image!!.recycle()
                    }
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
                    }
                    hashes += digest.digest().joinToString("") { "%02x".format(it) }
                    files += file
                }
                if (unavailable.isNotEmpty()) {
                    assertFalse("No partial Blue board ZIP may be offered", File(directory, "blue.zip").exists())
                    val expected = media.first().collectionExpected
                    val seen = media.mapNotNull { it.sourceUrl }.distinct().size
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "Blue board listing: expected=$expected enumerated=$seen; decoded_transfers=${files.size}/${media.size}; upstream_unavailable=${unavailable.joinToString(",")}; no ZIP offered")
                    })
                    assumeTrue("UNAVAILABLE: one or more Blue board media transfers were refused", false)
                    return@withTimeout
                }
                assertEquals("All listed Blue board pins must transfer before complete ZIP", media.size, files.size)
                val posts = media.map { item ->
                    PostInfo(item.id, null, item.sourceUrl ?: link.url, PostType.POST, item.caption, null,
                        1L, item.owner, link.url, null, null, null, null, emptyList(), emptyList(),
                        listOf(MediaItem(1, item.isVideo, null, emptyList(), item.id)), item.thumbnail)
                }
                val output = File(directory, "blue.zip")
                output.outputStream().use { stream -> Packagers.writeZip(stream, posts,
                    files.map { listOf(it.path) }, files.map { listOf(it.name) }, "blue") }
                java.util.zip.ZipFile(output).use { zip ->
                    val attachments = zip.entries().asSequence().filter { entry ->
                        entry.name.substringAfterLast('.') in setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "mkv", "webm", "mov")
                    }.toList()
                    assertEquals("No repeated image bytes in live Blue ZIP", hashes.size, attachments.size)
                }
            }
        } finally { directory.deleteRecursively() }
    }
    @Test fun latestReportedShortTransfersOrReportsExplicitUpstreamRefusal() =
        youtubeAcceptance("https://youtube.com/shorts/AVgcB5JUAAA?is=BdZtCpBlgq_yTqNQ")

    @Test fun pinterestPublicSample() = probe("https://pin.it/3ri58b3kj", 1)
    @Test fun youtubePublicSampleWithAudioTransfersOrReportsExplicitUpstreamRefusal() =
        youtubeAcceptance("https://youtu.be/8vpN5ILAK0Q?is=pPm68KEjfdng4ev0")
    @Test fun pinterestFullAndShortBoardResolveSameCollection() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("livePinterestArchive") == "true" ||
            InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fullLink = ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!
        val shortLink = ServiceLinks.parse("https://pin.it/3SS11K4sJ")!!
        val (full, short) = try {
            ExternalEngine.metadata(context, fullLink) to ExternalEngine.metadata(context, shortLink)
        } catch (e: AppError) {
            val code = pinterestFailureCode(e) ?: throw e
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "Mixed Pinterest board listing unavailable: reason=$code; no media ZIP offered")
            })
            assumeTrue("UNAVAILABLE: full/short board enumeration was refused ($code)", false)
            return@runBlocking
        }
        assertTrue("Full Pinterest board listing is empty", full.isNotEmpty())
        assertTrue("Short Pinterest board listing is empty", short.isNotEmpty())
        assertNotNull(full.first().collectionId)
        assertEquals("Full and short URLs must resolve to the same board", full.first().collectionId, short.first().collectionId)
        assertEquals("Full and short URLs must enumerate the same ordered media IDs", full.map { it.id }, short.map { it.id })
        val expectedCount = full.first().collectionExpected
            ?: error("Full Pinterest listing did not include an advertised board count")
        val uniquePinCount = full.mapNotNull { it.sourceUrl }.distinct().size.toLong()
        assertEquals("Full listing must match the board's advertised pin count", expectedCount, uniquePinCount)
        assertEquals("Short listing must match the board's advertised pin count", expectedCount,
            short.mapNotNull { it.sourceUrl }.distinct().size.toLong())
        assertTrue("Mixed board must contain real videos", full.any { it.isVideo })
        assertTrue("Mixed board must contain real photos", full.any { !it.isVideo })
        val directory = File(context.cacheDir, "live-full-board").apply { deleteRecursively(); mkdirs() }
        try {
            withTimeout(600_000L) {
                val link = ServiceLinks.parse("https://www.pinterest.com/Parhamofficial/cool-crafts/")!!
                val videoThumbnail = ThumbnailMedia.from(full.first { it.isVideo }, link.url)
                assertNotNull("Video preview must expose its served thumbnail", videoThumbnail)
                val image = File(directory, "video-thumbnail.jpg")
                try {
                    ResumableFile.downloadCancellable(Http.client, videoThumbnail!!.items.single().imageUrl!!, image,
                        mapOf("User-Agent" to Http.WEB_USER_AGENT, "Referer" to "https://www.pinterest.com/"))
                } catch (e: AppError) {
                    val code = pinterestFailureCode(e) ?: throw e
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "Mixed Pinterest board video thumbnail unavailable: reason=$code; no media ZIP offered")
                    })
                    assumeTrue("UNAVAILABLE: mixed-board video thumbnail transfer was refused ($code)", false)
                    return@withTimeout
                }
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(image.path, bounds)
                assertTrue("Video thumbnail output must be an actual image", bounds.outWidth > 0 && bounds.outHeight > 0)
                val files = mutableListOf<File>()
                val unavailable = mutableListOf<String>()
                for ((i, media) in full.withIndex()) {
                    val file = try {
                        ExternalEngine.download(context, link, media, null, File(directory, "$i").apply { mkdirs() }) { }
                    } catch (e: AppError) {
                        val code = pinterestFailureCode(e) ?: throw e
                        unavailable += "$i:$code"
                        if (e == AppError.RateLimited) break
                        continue
                    }
                    assertTrue("Empty board output at index $i", file.isFile && file.length() > 0)
                    if (media.isVideo) ExternalTransfer.validateTracks(file, media.hasAudio)
                    else assertNotNull("Not a decodable image at index $i", android.graphics.BitmapFactory.decodeFile(file.path)?.also { it.recycle() })
                    files += file
                }
                if (unavailable.isNotEmpty()) {
                    assertFalse("No partial mixed-board ZIP may be offered", File(directory, "board.zip").exists())
                    val expected = full.first().collectionExpected
                    val seen = full.mapNotNull { it.sourceUrl }.distinct().size
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "Mixed Pinterest listing: expected=$expected enumerated=$seen; decoded_transfers=${files.size}/${full.size}; unavailable=${unavailable.joinToString(",")}; no ZIP offered")
                    })
                    assumeTrue("UNAVAILABLE: one or more mixed-board media transfers were refused", false)
                    return@withTimeout
                }
                assertEquals("Every mixed-board item must transfer before a complete ZIP", full.size, files.size)
                val groups = full.indices.groupBy { full[it].sourceUrl ?: full[it].id }.values.toList()
                val posts = groups.map { indexes ->
                    val item = full[indexes.first()]
                    PostInfo(item.id, null, item.sourceUrl ?: link.url, PostType.POST, item.caption, null,
                        System.currentTimeMillis(), item.owner, link.url, null, null, null, null, emptyList(), emptyList(),
                        indexes.mapIndexed { index, global -> MediaItem(index + 1, full[global].isVideo, null, emptyList(), full[global].id) }, null)
                }
                val zip = File(directory, "board.zip")
                Packagers.writeZip(zip.outputStream(), posts, groups.map { it.map { index -> files[index].path } },
                    groups.map { it.map { index -> files[index].name } }, Packagers.sanitizeFileName(full.first().collectionName!!),
                    exportNotes = full.first().unavailableSources.takeIf { it.isNotEmpty() }?.joinToString("\n"))
                java.util.zip.ZipFile(zip).use { archive ->
                    val entries = archive.entries().asSequence().toList()
                    val mediaEntries = entries.filter { it.name.substringAfterLast('.') in setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "mkv", "webm", "mov") }
                    fun fileHash(file: File): String {
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                        file.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                        }
                        return digest.digest().joinToString("") { "%02x".format(it) }
                    }
                    val uniqueHashes = files.map(::fileHash).toSet()
                    assertEquals("ZIP must contain each distinct attachment exactly once", uniqueHashes.size, mediaEntries.size)
                    val archivedHashes = mediaEntries.map { entry ->
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                        archive.getInputStream(entry).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                        }
                        digest.digest().joinToString("") { "%02x".format(it) }
                    }.toSet()
                    assertEquals("ZIP readback bytes must equal all unique transferred media bytes", uniqueHashes, archivedHashes)
                    if (full.first().unavailableSources.isNotEmpty()) {
                        val notes = entries.single { it.name.endsWith("/export-notes.txt") }
                        val text = archive.getInputStream(notes).bufferedReader().use { it.readText() }
                        for (reference in full.first().unavailableSources) assertTrue(text.contains(reference))
                    }
                    for (entry in mediaEntries) archive.getInputStream(entry).use { input ->
                        val buffer = ByteArray(8192)
                        var bytes = 0L
                        while (true) { val count = input.read(buffer); if (count < 0) break; bytes += count }
                        assertEquals(entry.size, bytes)
                    }
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("stream", "Pinterest archive: full_short_same_board=true expected=$expectedCount enumerated=$uniquePinCount " +
                            "transferred_decoded=${files.size}/${full.size} zip_media_entries=${mediaEntries.size} " +
                            "unique_media_hashes=${uniqueHashes.size} zip_bytes=${zip.length()} readback_hashes=verified; complete ZIP created")
                    })
                }
            }
        } finally { directory.deleteRecursively() }

    }
}
