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
        video: suspend (String) -> List<ExternalMedia>): List<ExternalMedia> {
        require(ServiceLinks.isPinterestBoard(link))
        val parts = URI(link.url).path.trim('/').split('/')
        val board = resource("Board", JSONObject().put("username", parts[0]).put("slug", parts[1]))
            .optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-board-missing")
        val id = board.optString("id")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.ExternalAccessBlocked("pinterest-board-id")
        if (board.optBoolean("is_secret")) throw AppError.PrivateContent
        val name = board.optString("name").ifBlank { parts[1] }
        val expected = board.optLong("pin_count", -1)
        val output = mutableListOf<ExternalMedia>()
        val seenPins = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val options = JSONObject().put("board_id", id).put("page_size", 100)
            cursor?.let { options.put("bookmarks", JSONArray(listOf(it))) }
            val page = resource("BoardFeed", options)
            val pins = page.optJSONArray("data") ?: throw AppError.ExternalAccessBlocked("pinterest-board-feed-missing")
            var added = 0
            for (i in 0 until pins.length()) {
                currentCoroutineContext().ensureActive()
                val pin = pins.optJSONObject(i) ?: throw AppError.ExternalAccessBlocked("pinterest-board-invalid-entry")
                // BoardFeed also contains layout/recommendation placeholders without a pin type.
                if (pin.optString("type") != "pin") continue
                val pinId = pin.optString("id")
                if (!pinId.matches(Regex("[0-9]+"))) {
                    // Schema only: never log full responses, destination URLs or tokens.
                    val shape = when {
                        !pin.has("id") -> "missing"
                        pin.isNull("id") -> "null"
                        pinId.isBlank() -> "blank"
                        pin.opt("id") is JSONObject -> "object"
                        pinId.matches(Regex("[0-9_-]+")) -> "numeric-separated"
                        else -> "opaque"
                    }
                    val fields = listOf("pin_id", "entity_id", "url", "pin_url", "link", "images", "videos", "node", "pin", "is_unavailable", "is_ad")
                        .filter { pin.has(it) }.joinToString(",")
                    throw AppError.ExternalAccessBlocked("pinterest-board-pin-id:$shape:length=${pinId.length}:fields=$fields")
                }
                if (!seenPins.add(pinId)) continue
                added++
                val source = "https://www.pinterest.com/pin/$pinId/"
                val media = PinterestPublic.parseImages(pin, pinId) ?: video(source)
                if (media.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-board-empty-pin")
                output += media.map { it.copy(sourceUrl = source, collectionName = name,
                    collectionOwner = parts[0], collectionId = id) }
            }
            val next = page.optString("bookmark").takeUnless { it.isBlank() || it == "null" || it == "-end-" }
            if (next == null) {
                if (expected >= 0 && seenPins.size.toLong() < expected)
                    throw AppError.ExternalAccessBlocked("pinterest-board-incomplete")
                break
            }
            if (!seenCursors.add(next) || added == 0)
                throw AppError.ExternalAccessBlocked("pinterest-board-pagination-stalled")
            cursor = next
        }
        if (output.isEmpty()) throw AppError.NotFound
        return output
    }
}
