package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Native Kotlin adaptation of gallery-dl's independent board/section queues and
 * pinterest-dl's bounded batches, rolling bookmark window, and empty-page retry.
 * It uses Aumakua's media models and transfer pipeline rather than launching either
 * Python CLI, so pin enumeration and file download remain separately verifiable.
 */
object PinterestBoards {
    suspend fun resolve(link: ServiceLinks.Link,
        resource: suspend (String, JSONObject) -> JSONObject,
        video: suspend (String) -> List<ExternalMedia>,
        supplement: suspend (String, Long, List<ExternalMedia>) -> List<ExternalMedia> = { _, _, _ -> emptyList() }): List<ExternalMedia> {
        require(ServiceLinks.isPinterestBoard(link))
        val parts = URI(link.url).path.trim('/').split('/')
        fun boardOptions() = JSONObject().put("username", parts[0]).put("slug", parts[1]).put("field_set_key", "detailed")
        val board = resource("Board", boardOptions())
            .optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-board-missing")
        val id = board.optString("id")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.ExternalAccessBlocked("pinterest-board-id")
        if (board.optBoolean("is_secret")) throw AppError.PrivateContent
        val name = board.optString("name").ifBlank { parts[1] }
        // Board.pin_count is the board-wide target. Section pin counts describe
        // subsets of that board and section feeds may overlap BoardFeed; never add
        // section counters to the board counter.
        var expectedBoardPins = board.optLong("pin_count", -1)
        if (expectedBoardPins < 0) throw AppError.ExternalAccessBlocked("pinterest-board-pin-count-missing")
        if (!board.has("section_count") || board.isNull("section_count"))
            throw AppError.ExternalAccessBlocked("pinterest-board-section-count-missing")
        val advertisedSections = board.optInt("section_count", -1)
        if (advertisedSections < 0) throw AppError.ExternalAccessBlocked("pinterest-board-section-count-invalid")
        val output = mutableListOf<ExternalMedia>()
        val seenPins = mutableSetOf<String>()
        val sections = mutableListOf<JSONObject>()
        var opaqueMediaUnavailable = 0
        var mediaUnavailable = 0
        var sectionCountMismatches = 0
        var sectionPages = 0
        var sectionCursorCount = 0
        var feedCursorCount = 0
        var feedPages = 0
        if (advertisedSections > 0) {
            val seenSectionCursors = mutableSetOf<String>()
            val sectionBookmarks = mutableListOf<String>()
            while (true) {
                currentCoroutineContext().ensureActive()
                val options = JSONObject().put("board_id", id).put("page_size", 50)
                    .put("bookmarks", JSONArray(sectionBookmarks)).put("redux_normalize_feed", true)
                val page = resource("BoardSections", options)
                sectionPages++
                val rows = page.optJSONArray("data") ?: throw AppError.ExternalAccessBlocked("pinterest-sections-missing")
                for (i in 0 until rows.length()) {
                    val section = rows.getJSONObject(i)
                    if (!section.optString("id").matches(Regex("[0-9]+")))
                        throw AppError.ExternalAccessBlocked("pinterest-section-id")
                    if (!section.has("pin_count") || section.isNull("pin_count") || section.optLong("pin_count", -1) < 0)
                        throw AppError.ExternalAccessBlocked("pinterest-section-pin-count-missing")
                    if (sections.none { it.getString("id") == section.getString("id") }) sections += section
                }
                val returned = nextBookmarks(page)
                if (returned.isEmpty()) break
                val fresh = returned.filterNot(seenSectionCursors::contains)
                if (fresh.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-sections-pagination-stalled")
                fresh.forEach { seenSectionCursors += it }
                sectionCursorCount += fresh.size
                sectionBookmarks += fresh
                if (sectionBookmarks.size > 3) sectionBookmarks.subList(0, sectionBookmarks.size - 3).clear()
            }
            if (sections.size != advertisedSections)
                throw AppError.ExternalAccessBlocked("pinterest-sections-incomplete")
        }
        var expectedTotalPins = expectedBoardPins
        // BoardFeed and section feeds are independently enumerated. A section feed
        // can repeat IDs already present in BoardFeed, so completeness is based on
        // the unique union matching the board-wide counter, while each section's
        // own count is checked against that feed separately.
        val baseFeedPins = mutableSetOf<String>()
        val feeds = listOf<JSONObject?>(null) + sections
        var totalPages = 0
        for (section in feeds) {
            val seenCursors = mutableSetOf<String>()
            val feedBookmarks = mutableListOf<String>()
            val feedPins = mutableSetOf<String>()
            var emptyPages = 0
            var emptyResponseRetries = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val options = JSONObject().put("page_size", 50).put("bookmarks", JSONArray(feedBookmarks))
                    .put("field_set_key", "react_grid_pin").put("redux_normalize_feed", true)
                if (section == null) options.put("board_id", id).put("board_url", "/${parts[0]}/${parts[1]}/")
                    .put("prepend", false).put("currentFilter", -1).put("filter_section_pins", true)
                    .put("sort", "default").put("layout", "default")
                else options.put("section_id", section.getString("id"))
                val page = resource(if (section == null) "BoardFeed" else "BoardSectionPins", options)
                totalPages++
                feedPages++
                val pins = page.optJSONArray("data") ?: page.optJSONObject("data")?.optJSONArray("results") ?: throw AppError.ExternalAccessBlocked("pinterest-board-feed-missing")
                var added = 0
                for (i in 0 until pins.length()) {
                    currentCoroutineContext().ensureActive()
                    val pin = pins.optJSONObject(i) ?: throw AppError.ExternalAccessBlocked("pinterest-board-invalid-entry")
                    // BoardFeed also contains layout/recommendation placeholders without a pin type.
                    if (pin.optString("type") != "pin") continue
                    val pinId = pin.optString("id")
                    // Logged-out feeds also return opaque e1_ IDs. They are identities, not
                    // numeric PinResource addresses; consume their served media in-place.
                    if (!pinId.matches(Regex("[0-9]+|e1_[A-Za-z0-9_-]{16,256}")))
                        throw AppError.ExternalAccessBlocked("pinterest-board-pin-id")
                    if (feedPins.add(pinId)) added++
                    if (section == null) baseFeedPins.add(pinId)
                    if (!seenPins.add(pinId)) {
                        // Feed may contain section pins already: retain identity once and annotate it.
                        if (section != null) {
                            val label = section.optString("title").ifBlank { section.optString("name") }
                            for (j in output.indices) if (output[j].id.substringBefore(':') == pinId)
                                output[j] = output[j].copy(collectionSection = label)
                        }
                        continue
                    }
                    val numeric = pinId.all { it.isDigit() }
                    val source = if (numeric) "https://www.pinterest.com/pin/$pinId/" else "${link.url}#pin=$pinId"
                    val embedded = PinterestPublic.embeddedLink(pin)
                    val served = try { PinterestPublic.parseFeedMedia(pin, pinId) }
                        catch (_: AppError.NotFound) { null }
                    if (served == null && embedded == null && !numeric) {
                        // Continue consuming independent section/feed cursors so the final
                        // refusal can distinguish a fully enumerated board with opaque media
                        // from an early/truncated listing. Never fabricate a media item.
                        opaqueMediaUnavailable++
                        mediaUnavailable++
                        continue
                    }
                    val media = try {
                        served ?: if (embedded != null)
                            video(embedded.url).map { it.copy(id = "$pinId:${it.id}", embeddedUrl = embedded.url, embeddedId = it.id) }
                            else video(source)
                    } catch (e: AppError.NotFound) {
                        mediaUnavailable++
                        continue
                    } catch (e: AppError.ExternalAccessBlocked) {
                        if (e.stage !in setOf("external-http-404", "pinterest-resource-http-404", "external-extractor-or-access")) throw e
                        mediaUnavailable++
                        continue
                    }
                    if (media.isEmpty()) {
                        mediaUnavailable++
                        continue
                    }
                    output += media.map { it.copy(sourceUrl = source, collectionName = name,
                        collectionOwner = parts[0], collectionId = id, collectionExpected = expectedTotalPins,
                        collectionSection = section?.optString("title")?.ifBlank { section.optString("name") }) }
                }
                val returned = nextBookmarks(page)
                if (returned.isEmpty()) {
                    val expectedFeed = section?.getLong("pin_count") ?: expectedBoardPins
                    if (added == 0 && feedPins.size.toLong() < expectedFeed && emptyResponseRetries < 2) {
                        delay(250L shl emptyResponseRetries)
                        emptyResponseRetries++
                        continue
                    }
                    break
                }
                if (added > 0) emptyResponseRetries = 0
                val fresh = returned.filterNot(seenCursors::contains)
                if (fresh.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-board-pagination-stalled")
                fresh.forEach { seenCursors += it }
                feedCursorCount += fresh.size
                emptyPages = if (added == 0) emptyPages + 1 else 0
                // Keep the latest three server bookmarks like pinterest-dl. Layout-only
                // pages may still advance the cursor; repeated/empty advances fail closed.
                if (emptyPages >= 3) throw AppError.ExternalAccessBlocked("pinterest-board-pagination-stalled")
                feedBookmarks += fresh
                if (feedBookmarks.size > 3) feedBookmarks.subList(0, feedBookmarks.size - 3).clear()
            }
            if (section != null && feedPins.size.toLong() != section.getLong("pin_count"))
                sectionCountMismatches++
        }
        // The board feed may include section pins (overlap) or omit them (union).
        // It is only contradictory when it alone exceeds the board-wide count.
        var boardFeedOverrun = baseFeedPins.size.toLong() > expectedBoardPins
        var aggregateListingMismatch = seenPins.size.toLong() != expectedTotalPins
        var refreshedCountNeedsIdentityConfirmation = false
        if (boardFeedOverrun || sectionCountMismatches > 0 || aggregateListingMismatch) {
            // Board counts and feeds are read sequentially. For a small unsectioned
            // board, re-read the counter once before refusing a mismatch: the board may
            // have changed during enumeration. A changed count is usable only when it
            // exactly matches the feed's unique IDs; the independent widget supplement
            // below must then confirm the same complete identity set before acceptance.
            if (sections.isEmpty() && expectedBoardPins in 1L..50L && seenPins.isNotEmpty()) {
                val refreshedBoard = try {
                    resource("Board", boardOptions()).optJSONObject("data")
                } catch (e: AppError.RateLimited) {
                    throw e
                } catch (_: AppError) {
                    null
                }
                val refreshedCount = refreshedBoard?.optLong("pin_count", -1) ?: -1
                if (refreshedBoard != null && refreshedBoard.optString("id") == id &&
                    !refreshedBoard.optBoolean("is_secret") && refreshedBoard.optInt("section_count", -1) == 0 &&
                    refreshedCount == seenPins.size.toLong() &&
                    refreshedCount != expectedBoardPins) {
                    expectedBoardPins = refreshedCount
                    expectedTotalPins = refreshedCount
                    refreshedCountNeedsIdentityConfirmation = true
                    boardFeedOverrun = baseFeedPins.size.toLong() > expectedBoardPins
                    aggregateListingMismatch = seenPins.size.toLong() != expectedTotalPins
                }
            }
            // A widget is only a bounded supplement for an unsectioned small board;
            // it must match the (possibly refreshed) authoritative count and all identities.
            val extra = if (sections.isEmpty() && expectedBoardPins <= 50) try {
                supplement(id, expectedBoardPins, output.toList())
            } catch (e: AppError.RateLimited) {
                throw e
            } catch (_: AppError) {
                emptyList()
            } else emptyList()
            val extraPinIds = extra.map { it.id.substringBefore(':') }.toSet()
            val listed = extraPinIds.size
            // A second feed may repair an omitted item, but it may not silently replace
            // contradictory IDs from the primary source just because the counts match.
            val identitiesReconcile = baseFeedPins.all(extraPinIds::contains)
            if (listed.toLong() == expectedTotalPins && identitiesReconcile &&
                extra.none { it.unavailableSources.isNotEmpty() })
                return extra.map { it.copy(collectionName = name, collectionOwner = parts[0],
                    collectionId = id, collectionExpected = expectedTotalPins, collectionSectionCount = sections.size,
                    collectionSectionPages = sectionPages, collectionSectionCursors = sectionCursorCount,
                    collectionFeedPages = feedPages, collectionFeedCursors = feedCursorCount) }
        }
        val paginationEvidence = "section_pages=$sectionPages:section_cursors=$sectionCursorCount:" +
            "feed_pages=$feedPages:feed_cursors=$feedCursorCount"
        if (boardFeedOverrun || sectionCountMismatches > 0 || aggregateListingMismatch || refreshedCountNeedsIdentityConfirmation)
            throw AppError.ExternalAccessBlocked(
            "pinterest-board-incomplete:expected=$expectedTotalPins:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_mismatches=$sectionCountMismatches:$paginationEvidence")
        if (opaqueMediaUnavailable > 0) throw AppError.ExternalAccessBlocked(
            "pinterest-board-opaque-media-unavailable:expected=$expectedTotalPins:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_mismatches=$sectionCountMismatches:$paginationEvidence")
        if (mediaUnavailable > 0) throw AppError.ExternalAccessBlocked(
            "pinterest-board-item-unavailable:expected=$expectedTotalPins:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_mismatches=$sectionCountMismatches:unavailable=$mediaUnavailable:$paginationEvidence")
        if (output.isEmpty()) throw AppError.NotFound
        return output.map { it.copy(collectionSectionCount = sections.size,
            collectionSectionPages = sectionPages, collectionSectionCursors = sectionCursorCount,
            collectionFeedPages = feedPages, collectionFeedCursors = feedCursorCount) }
    }
    private fun nextBookmarks(page: JSONObject): List<String> {
        val array = page.optJSONArray("bookmarks")
        val candidates = if (array != null) (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { array.opt(index) is String }
        } else emptyList()
        val single = page.optString("bookmark").takeIf { page.opt("bookmark") is String }
        val all = (candidates + listOfNotNull(single)).distinct()
        if (all.any { it == "-end-" || it.startsWith("Y2JOb25lO") }) return emptyList()
        return all.filter { it.isNotBlank() && it != "null" }.takeLast(3)
    }

    internal suspend fun fromPublicEmbed(link: ServiceLinks.Link, root: JSONObject,
        resolve: suspend (String) -> List<ExternalMedia>): List<ExternalMedia>? {
        require(ServiceLinks.isPinterestBoard(link))
        val data = root.optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-widget-data")
        val board = data.optJSONObject("board") ?: return null
        val expected = board.optLong("pin_count", -1)
        // The embed payload has no section cursors or assignments. It is usable only
        // when it explicitly identifies an unsectioned board and the pin count matches.
        if (!board.has("section_count") || board.isNull("section_count") ||
            board.optInt("section_count", -1) != 0 || expected !in 1..50) return null
        val id = board.optString("id")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.ExternalAccessBlocked("pinterest-widget-board-id")
        val path = URI(link.url).path.trim('/')
        if (board.optString("url").trim('/') != path || board.optBoolean("is_secret"))
            throw AppError.ExternalAccessBlocked("pinterest-widget-board-mismatch")
        val ids = PinterestPublic.parseWidgetIds(root, id)
        if (ids.size.toLong() != expected) return null
        val pins = data.getJSONArray("pins")
        val unique = (0 until pins.length()).map { pins.getJSONObject(it) }.distinctBy { it.getString("id") }
        val result = recoverWidget(unique, emptyList(), expected, resolve)
        // A stale counter cannot prove a complete listing. Preserve no partial archive;
        // refuse if the widget's unique identity count disagrees with its own metadata.
        if (result.mapNotNull { it.sourceUrl }.distinct().size.toLong() != expected ||
            result.any { it.unavailableSources.isNotEmpty() })
            throw AppError.ExternalAccessBlocked("pinterest-widget-count-mismatch")
        val owner = path.substringBefore('/')
        return result.map { it.copy(collectionName = board.optString("name").ifBlank { path.substringAfter('/') },
            collectionOwner = owner, collectionId = id) }
    }

    /** Cross-listing identity is matched one-to-one by Pinterest's served image key.
     * Keep the richer feed renditions and all story pages; never deduplicate distinct
     * saved pins merely because they share a picture. Widget-only pins use served media. */
    internal suspend fun recoverWidget(pins: List<JSONObject>, feed: List<ExternalMedia>,
                                       expected: Long? = null, resolve: suspend (String) -> List<ExternalMedia>): List<ExternalMedia> {
        val available = mutableMapOf<String, java.util.ArrayDeque<List<ExternalMedia>>>()
        feed.groupBy { it.sourceUrl ?: it.id }.values.forEach { group ->
            (group.first().pinImageKey ?: PinterestPublic.imageKey(group.first().thumbnail ?: group.first().directUrl))?.let { key ->
                available.getOrPut(key) { java.util.ArrayDeque() }.add(group)
            }
        }
        val recovered = mutableListOf<ExternalMedia>()
        val unavailable = mutableListOf<String>()
        for (pin in pins) {
            currentCoroutineContext().ensureActive()
            val id = pin.getString("id")
            require(id.matches(Regex("[0-9]+")))
            val source = "https://www.pinterest.com/pin/$id/"
            val matching = PinterestPublic.imageKey(PinterestPublic.cover(pin))?.let { available[it]?.pollFirst() }
            val embedded = PinterestPublic.embeddedLink(pin)
            val media = matching?.map { item -> item.copy(id = id + item.id.removePrefix(item.id.substringBefore(':'))) }
                ?: try {
                    PinterestPublic.parseFeedMedia(pin, id) ?: if (embedded == null) resolve(source) else resolve(embedded.url).map {
                        it.copy(id = "$id:${it.id}", embeddedUrl = embedded.url, embeddedId = it.id)
                    }
                }
                catch (e: AppError) {
                    if (e is AppError.RateLimited) throw e
                    if (e is AppError.NotFound && embedded == null) { unavailable += source; continue }
                    val fields = listOf("images", "videos", "story_pin_data", "embed", "is_video").filter { pin.has(it) }.joinToString(",")
                    val pages = pin.optJSONObject("story_pin_data")?.optJSONArray("pages")?.length() ?: -1
                    val cause = (e as? AppError.ExternalAccessBlocked)?.stage
                        ?: (e as? AppError.PublicAccessBlocked)?.stage
                        ?: (e as? AppError.Unknown)?.raw?.takeIf { it.matches(Regex("HTTP [0-9]{3}")) }
                        ?: e.messageKey
                    throw AppError.ExternalAccessBlocked("pinterest-board-item-unavailable:cause=$cause:fields=$fields:pages=$pages:storyKeys=${pin.optJSONObject("story_pin_data")?.keys()?.asSequence()?.toList()?.sorted()?.joinToString(",")}:video=${pin.opt("is_video")}:embedType=${pin.optJSONObject("embed")?.optString("type")}")
                }
            if (media.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-widget-media-unavailable")
            recovered += media.map { it.copy(sourceUrl = source) }
        }
        if (unavailable.isNotEmpty()) {
            val actual = recovered.mapNotNull { it.sourceUrl }.distinct().size.toLong()
            throw AppError.ExternalAccessBlocked(
                "pinterest-board-item-unavailable:expected=$expected:available=$actual:unavailable=${unavailable.size}")
        }
        val actual = recovered.mapNotNull { it.sourceUrl }.distinct().size.toLong()
        if (expected != null && expected >= 0 && actual != expected)
            throw AppError.ExternalAccessBlocked("pinterest-widget-count-mismatch:expected=$expected:available=$actual")
        return recovered.map { it.copy(collectionExpected = expected) }
    }

}
