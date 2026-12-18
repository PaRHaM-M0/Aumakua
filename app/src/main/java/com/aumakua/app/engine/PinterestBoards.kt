package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Public board pagination, never a video-only playlist or a silently truncated first page. */
object PinterestBoards {
    suspend fun resolve(link: ServiceLinks.Link,
        resource: suspend (String, JSONObject) -> JSONObject,
        video: suspend (String) -> List<ExternalMedia>,
        supplement: suspend (String, Long, List<ExternalMedia>) -> List<ExternalMedia> = { _, _, _ -> emptyList() }): List<ExternalMedia> {
        require(ServiceLinks.isPinterestBoard(link))
        val parts = URI(link.url).path.trim('/').split('/')
        val board = resource("Board", JSONObject().put("username", parts[0]).put("slug", parts[1]).put("field_set_key", "detailed"))
            .optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-board-missing")
        val id = board.optString("id")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.ExternalAccessBlocked("pinterest-board-id")
        if (board.optBoolean("is_secret")) throw AppError.PrivateContent
        val name = board.optString("name").ifBlank { parts[1] }
        val expected = board.optLong("pin_count", -1)
        val output = mutableListOf<ExternalMedia>()
        val seenPins = mutableSetOf<String>()
        val sections = mutableListOf<JSONObject>()
        var opaqueMediaUnavailable = 0
        var mediaUnavailable = 0
        var sectionMissingPins = 0L
        var sectionPages = 0
        var sectionCursorCount = 0
        var feedCursorCount = 0
        var feedPages = 0
        val advertisedSections = board.optInt("section_count").coerceAtLeast(0)
        if (advertisedSections > 0) {
            val seenSectionCursors = mutableSetOf<String>()
            var sectionCursor: String? = null
            do {
                currentCoroutineContext().ensureActive()
                val options = JSONObject().put("board_id", id).put("page_size", 100)
                    .put("board_url", "/${parts[0]}/${parts[1]}/").put("isPrefetch", false).put("redux_normalize_feed", true)
                sectionCursor?.let { options.put("bookmarks", JSONArray(listOf(it))) }
                val page = resource("BoardSections", options)
                sectionPages++
                val rows = page.optJSONArray("data") ?: throw AppError.ExternalAccessBlocked("pinterest-sections-missing")
                for (i in 0 until rows.length()) {
                    val section = rows.getJSONObject(i)
                    if (!section.optString("id").matches(Regex("[0-9]+")))
                        throw AppError.ExternalAccessBlocked("pinterest-section-id")
                    if (sections.none { it.getString("id") == section.getString("id") }) sections += section
                }
                sectionCursor = nextBookmark(page)
                if (sectionCursor != null) sectionCursorCount++
                if (sectionCursor != null && !seenSectionCursors.add(sectionCursor))
                    throw AppError.ExternalAccessBlocked("pinterest-sections-pagination-stalled")
            } while (sectionCursor != null)
            if (sections.size < board.optInt("section_count"))
                throw AppError.ExternalAccessBlocked("pinterest-sections-incomplete")
        }
        // BoardFeed covers unsectioned pins; each section has an independent cursor.
        val feeds = listOf<JSONObject?>(null) + sections
        var totalPages = 0
        for (section in feeds) {
            val seenCursors = mutableSetOf<String>()
            val feedPins = mutableSetOf<String>()
            var cursor: String? = null
            var emptyPages = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val options = JSONObject().put("board_id", id).put("board_url", "/${parts[0]}/${parts[1]}/")
                    .put("field_set_key", "react_grid_pin").put("prepend", false)
                cursor?.let { options.put("bookmarks", JSONArray(listOf(it))) }
                if (section != null) options.put("section_id", section.getString("id"))
                    .put("currentFilter", -1).put("redux_normalize_feed", true)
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
                        collectionOwner = parts[0], collectionId = id, collectionExpected = expected.takeIf { it >= 0 },
                        collectionSection = section?.optString("title")?.ifBlank { section.optString("name") }) }
                }
                val next = nextBookmark(page)
                if (next == null) break
                feedCursorCount++
                emptyPages = if (added == 0) emptyPages + 1 else 0
                // Layout-only or overlapping pages can still carry a valid next cursor.
                // Never stop on the first such page, nor spin forever on an empty feed.
                if (!seenCursors.add(next) || emptyPages >= 3)
                    throw AppError.ExternalAccessBlocked("pinterest-board-pagination-stalled")
                cursor = next
            }
            if (section != null) {
                val advertisedPins = section.optLong("pin_count", -1)
                if (advertisedPins >= 0) sectionMissingPins += (advertisedPins - feedPins.size).coerceAtLeast(0)
            }
        }
        val boardCountIncomplete = expected >= 0 && seenPins.size.toLong() < expected
        if (boardCountIncomplete) {
            // A widget remains an explicitly count-checked supplement, never section enumeration.
            val extra = if (sections.isEmpty() && expected <= 50) supplement(id, expected, output.toList()) else emptyList()
            val listed = extra.mapNotNull { it.sourceUrl }.distinct().size
            if (listed.toLong() >= expected) return extra.map { it.copy(collectionName = name,
                collectionOwner = parts[0], collectionId = id, collectionSectionCount = sections.size,
                collectionSectionPages = sectionPages, collectionSectionCursors = sectionCursorCount,
                collectionFeedPages = feedPages, collectionFeedCursors = feedCursorCount) }
        }
        val paginationEvidence = "section_pages=$sectionPages:section_cursors=$sectionCursorCount:" +
            "feed_pages=$feedPages:feed_cursors=$feedCursorCount"
        if (boardCountIncomplete || sectionMissingPins > 0) throw AppError.ExternalAccessBlocked(
            "pinterest-board-incomplete:expected=$expected:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_missing=$sectionMissingPins:$paginationEvidence")
        if (opaqueMediaUnavailable > 0) throw AppError.ExternalAccessBlocked(
            "pinterest-board-opaque-media-unavailable:expected=$expected:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_missing=$sectionMissingPins:$paginationEvidence")
        if (mediaUnavailable > 0) throw AppError.ExternalAccessBlocked(
            "pinterest-board-item-unavailable:expected=$expected:seen=${seenPins.size}:pages=$totalPages:" +
                "sections=${sections.size}:opaque=$opaqueMediaUnavailable:section_missing=$sectionMissingPins:unavailable=$mediaUnavailable:$paginationEvidence")
        if (output.isEmpty()) throw AppError.NotFound
        return output.map { it.copy(collectionSectionCount = sections.size,
            collectionSectionPages = sectionPages, collectionSectionCursors = sectionCursorCount,
            collectionFeedPages = feedPages, collectionFeedCursors = feedCursorCount) }
    }
    private fun nextBookmark(page: JSONObject): String? = page.optString("bookmark")
        .takeUnless { it.isBlank() || it == "null" || it == "-end-" || it.startsWith("Y2JOb25lO") }

    internal suspend fun fromPublicEmbed(link: ServiceLinks.Link, root: JSONObject,
        resolve: suspend (String) -> List<ExternalMedia>): List<ExternalMedia>? {
        require(ServiceLinks.isPinterestBoard(link))
        val data = root.optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-widget-data")
        val board = data.optJSONObject("board") ?: return null
        val expected = board.optLong("pin_count", -1)
        // The embed payload has no section cursors or assignments. Never use it as
        // a complete substitute for a section-based board listing.
        if (board.optInt("section_count") > 0 || expected !in 1..50) return null
        val id = board.optString("id")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.ExternalAccessBlocked("pinterest-widget-board-id")
        val path = URI(link.url).path.trim('/')
        if (board.optString("url").trim('/') != path || board.optBoolean("is_secret"))
            throw AppError.ExternalAccessBlocked("pinterest-widget-board-mismatch")
        val ids = PinterestPublic.parseWidgetIds(root, id)
        if (ids.size.toLong() < expected) return null
        val pins = data.getJSONArray("pins")
        val unique = (0 until pins.length()).map { pins.getJSONObject(it) }.distinctBy { it.getString("id") }
        val result = recoverWidget(unique, emptyList(), expected, resolve)
        // Pinterest counters can lag behind a newer listing (the reported Blue!
        // board advertises 47 while serving 48 valid image pins). Preserve all
        // valid listed identities, never discard a pin merely to fit the counter.
        if (result.mapNotNull { it.sourceUrl }.distinct().size.toLong() < expected)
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
        var matchedFeed = 0
        for (pin in pins) {
            currentCoroutineContext().ensureActive()
            val id = pin.getString("id")
            require(id.matches(Regex("[0-9]+")))
            val source = "https://www.pinterest.com/pin/$id/"
            val matching = PinterestPublic.imageKey(PinterestPublic.cover(pin))?.let { available[it]?.pollFirst() }
            if (matching != null) matchedFeed++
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
            val groups = feed.groupBy { it.sourceUrl ?: it.id }.size
            // An alternate listing can retain unavailable references. They may be excluded
            // only with exact authoritative count AND coverage of every actual feed pin.
            if (expected == null || expected < 0 || actual != expected || matchedFeed != groups)
                throw AppError.ExternalAccessBlocked("pinterest-board-unavailable-count-mismatch:expected=$expected:available=$actual:unavailable=${unavailable.size}:matched=$matchedFeed:feed=$groups")
        }
        return recovered.map { it.copy(unavailableSources = unavailable.toList(), collectionExpected = expected) }
    }

}
