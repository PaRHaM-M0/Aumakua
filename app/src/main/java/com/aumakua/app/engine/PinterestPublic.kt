package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Public Pin resource, not a board/search scraper. yt-dlp's Pinterest extractor is video-only.
 * Images use the largest URL actually returned by Pinterest, never a guessed /originals/ URL.
 */
object PinterestPublic {
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).build()

    fun imageMetadata(url: String): List<ExternalMedia>? {
        val id = java.net.URI(url).path.substringAfter("/pin/").substringBefore('/').substringAfterLast("--")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.InvalidLink("pinterest-pin-id")
        val options = JSONObject().put("id", id).put("field_set_key", "unauth_react_main_pin")
        val endpoint = "https://www.pinterest.com/resource/PinResource/get/".toHttpUrl().newBuilder()
            .addQueryParameter("data", JSONObject().put("options", options).toString()).build()
        val request = Request.Builder().url(endpoint).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Referer", "https://www.pinterest.com/pin/$id/")
            .header("X-Pinterest-PWS-Handler", "www/[username].js").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            val text = body.byteStream().use { it.readBytesBounded(4 * 1024 * 1024) }.toString(Charsets.UTF_8)
            return parseImages(JSONObject(text).getJSONObject("resource_response").getJSONObject("data"), id)
        }
    }

    internal fun resource(name: String, options: JSONObject): JSONObject {
        require(name in setOf("Board", "BoardFeed"))
        val source = options.optString("board_url").takeIf { it.matches(Regex("/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+/")) }
            ?: if (name == "Board") "/${options.getString("username")}/${options.getString("slug")}/" else "/"
        val endpoint = "https://www.pinterest.com/resource/${name}Resource/get/".toHttpUrl().newBuilder()
            .addQueryParameter("source_url", source)
            .addQueryParameter("data", JSONObject().put("options", options).put("context", JSONObject()).toString()).build()
        val request = Request.Builder().url(endpoint).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Referer", "https://www.pinterest.com$source")
            .header("X-Requested-With", "XMLHttpRequest").header("X-Pinterest-AppState", "active")
            .header("X-Pinterest-PWS-Handler", "www/[username]/[slug].js").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            val text = body.byteStream().use { it.readBytesBounded(16 * 1024 * 1024) }.toString(Charsets.UTF_8)
            return parseResourceEnvelope(JSONObject(text))
        }
    }

    internal fun widgetPins(boardUrl: String, expectedId: String): List<JSONObject> {
        val parsed = ServiceLinks.parse(boardUrl)?.takeIf { ServiceLinks.isPinterestBoard(it) }
            ?: throw AppError.InvalidLink("pinterest-widget-board")
        val path = java.net.URI(parsed.url).path.trim('/')
        val request = Request.Builder().url("https://widgets.pinterest.com/v3/pidgets/boards/$path/pins/")
            .header("User-Agent", Http.WEB_USER_AGENT).header("Referer", parsed.url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val text = response.body?.byteStream()?.use { it.readBytesBounded(4 * 1024 * 1024) }?.toString(Charsets.UTF_8)
                ?: throw AppError.Network
            val root = JSONObject(text)
            val ids = parseWidgetIds(root, expectedId).toSet()
            val pins = root.getJSONObject("data").getJSONArray("pins")
            return (0 until pins.length()).map { pins.getJSONObject(it) }.filter { it.optString("id") in ids }.distinctBy { it.getString("id") }
        }
    }

    internal fun parseWidgetIds(root: JSONObject, expectedId: String): List<String> {
        val data = root.optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-widget-data")
        val pins = data.optJSONArray("pins") ?: throw AppError.ExternalAccessBlocked("pinterest-widget-pins")
        val boardId = data.optJSONObject("board")?.optString("id")
        if (boardId != null && boardId != expectedId) throw AppError.ExternalAccessBlocked("pinterest-widget-board-mismatch")
        return (0 until pins.length()).map { index ->
            val pin = pins.getJSONObject(index)
            if (boardId == null && pin.optJSONObject("board")?.optString("id") != expectedId)
                throw AppError.ExternalAccessBlocked("pinterest-widget-board-mismatch")
            pin.optString("id").takeIf { it.matches(Regex("[0-9]+")) }
                ?: throw AppError.ExternalAccessBlocked("pinterest-widget-id")
        }.distinct()
    }

    internal fun parseResourceEnvelope(envelope: JSONObject): JSONObject {
        val response = envelope.optJSONObject("resource_response")
            ?: throw AppError.ExternalAccessBlocked("pinterest-resource-missing")
        if (response.optString("status") in setOf("failure", "error"))
            throw AppError.ExternalAccessBlocked("pinterest-resource-denied")
        // Pinterest uses both legacy singular bookmark and arrays in the full envelope.
        // Do not discard resource.options when unwrapping resource_response.
        if (!response.has("bookmark")) {
            val bookmarks = response.optJSONArray("bookmarks")
                ?: envelope.optJSONObject("resource")?.optJSONObject("options")?.optJSONArray("bookmarks")
            if (bookmarks != null && bookmarks.length() == 1 && bookmarks.opt(0) is String)
                response.put("bookmark", bookmarks.getString(0))
        }
        return response
    }

    /** Only supported public content URLs may leave Pinterest's served embed payload. */
    internal fun embeddedLink(data: JSONObject): ServiceLinks.Link? =
        data.optJSONObject("embed")?.optString("src")?.let(ServiceLinks::parse)?.takeIf {
            it.service in setOf(ServiceLinks.Service.YOUTUBE, ServiceLinks.Service.X, ServiceLinks.Service.TIKTOK)
        }

    internal fun parseImages(data: JSONObject, id: String): List<ExternalMedia>? {
        if (data.optString("id") != id) throw AppError.ExternalAccessBlocked("pinterest-id-mismatch")
        val story = data.optJSONObject("story_pin_data")
        // Widget records include {"id":null} and embed:{"src":null} for ordinary images.
        // Android's org.json can stringify JSON null as "null", unlike the JVM test version.
        // Only genuinely populated metadata must keep the thumbnail-as-video guard active.
        val hasStory = story?.keys()?.asSequence()?.any { key ->
            !story.isNull(key) && (key != "id" || story.optString(key).let { it.isNotBlank() && it != "null" })
        } == true
        val embed = data.optJSONObject("embed")
        val hasEmbed = embed != null && !embed.isNull("src") &&
            embed.optString("src").let { it.isNotBlank() && it != "null" }
        if (data.optBoolean("is_video") || data.optString("media_type") == "video" ||
            data.optJSONObject("videos") != null || hasStory || hasEmbed) return null
        val images = data.optJSONObject("images") ?: throw AppError.NotFound
        val candidates = images.keys().asSequence().mapNotNull { key -> images.optJSONObject(key) }
            .filter { validImage(it.optString("url")) }
        val image = candidates.maxByOrNull { it.optLong("width").coerceIn(0, 100_000) * it.optLong("height").coerceIn(0, 100_000) } ?: throw AppError.NotFound
        return listOf(ExternalMedia(id = id, title = data.optString("title").ifBlank { "Pinterest $id" },
            owner = owner(data),
            thumbnail = image.getString("url"), formats = emptyList(), hasAudio = false, isVideo = false,
            directUrl = image.getString("url"), caption = data.optString("description").takeIf { it.isNotBlank() }))
    }

    /** Use the actual feed payload: opaque IDs cannot be resolved through PinResource. */
    internal fun parseFeedMedia(data: JSONObject, id: String): List<ExternalMedia>? {
        if (data.optString("id") != id) throw AppError.ExternalAccessBlocked("pinterest-id-mismatch")
        val story = data.optJSONObject("story_pin_data")?.optJSONArray("pages")
        if (story != null && story.length() > 0) {
            val result = mutableListOf<ExternalMedia>()
            for (page in 0 until story.length()) {
                val blocks = story.optJSONObject(page)?.optJSONArray("blocks")
                    ?: throw AppError.ExternalAccessBlocked("pinterest-story-blocks-missing")
                for (block in 0 until blocks.length()) {
                    val node = blocks.optJSONObject(block) ?: continue
                    val video = node.optJSONObject("video")
                    val image = node.optJSONObject("image")
                    if (video == null && image == null) continue // text/decoration, not media
                    val child = JSONObject().put("id", "$id:$page:$block")
                        .put("title", data.optString("title")).put("description", data.optString("description"))
                        .put("closeup_attribution", data.optJSONObject("closeup_attribution"))
                    if (video != null) child.put("videos", video)
                    else child.put("images", JSONObject().put("orig", image))
                    result += parseFeedMedia(child, child.getString("id"))
                        ?: throw AppError.ExternalAccessBlocked("pinterest-story-media-unavailable")
                }
            }
            if (result.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-story-empty")
            return result
        }
        val list = data.optJSONObject("videos")?.optJSONObject("video_list")
        if (list != null) {
            val variants = list.keys().asSequence().mapNotNull { key -> list.optJSONObject(key) }
                .filter { validImage(it.optString("url")) &&
                    java.net.URI(it.optString("url")).path.substringAfterLast('.').lowercase() in setOf("mp4", "m3u8") }
                .map { VideoVariant(it.getString("url"), it.optInt("width"), it.optInt("height"), null) }
                .distinctBy { it.url }.toList()
            if (variants.isNotEmpty()) return listOf(ExternalMedia(id,
                data.optString("title").ifBlank { "Pinterest" },
                owner(data),
                data.optJSONObject("images")?.optJSONObject("orig")?.optString("url"),
                variants.mapIndexed { index, v -> ExternalFormat("feed-$index", v.width, v.height, 0, "progressive", "unknown") },
                hasAudio = false, directVariants = variants,
                caption = data.optString("description").takeIf { it.isNotBlank() }))
        }
        return parseImages(data, id)
    }

    internal fun imageKey(url: String?): String? = url?.takeIf(::validImage)?.let {
        java.net.URI(it).path.substringAfterLast('/').substringBeforeLast('.').takeIf { key -> key.isNotBlank() }
    }

    internal fun cover(data: JSONObject): String? {
        val images = data.optJSONObject("images") ?: return null
        return images.keys().asSequence().mapNotNull { images.optJSONObject(it)?.optString("url") }
            .firstOrNull { validImage(it) }
    }

    private fun owner(data: JSONObject): String = listOf("closeup_attribution", "native_creator", "pinner", "origin_pinner")
        .asSequence().mapNotNull { data.optJSONObject(it)?.optString("username") }
        .firstOrNull { it.isNotBlank() && it != "null" && !it.all(Char::isDigit) }.orEmpty()

    internal fun servedVideo(item: ExternalMedia, edge: Int?): String? = item.directVariants
        .filter { (edge == null || minOf(it.width, it.height) == edge) && validImage(it.url) }
        .maxWithOrNull(compareBy<VideoVariant> { it.width.toLong() * it.height }
            .thenBy { if (java.net.URI(it.url).path.endsWith(".mp4", true)) 1 else 0 })?.url

    private fun validImage(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
            (uri.host == "pinimg.com" || uri.host?.endsWith(".pinimg.com") == true)
    }.getOrDefault(false)

    suspend fun download(item: ExternalMedia, directory: File, edge: Int? = null, progress: (Float) -> Unit): File {
        val served = if (item.isVideo) item.directVariants.filter { edge == null || minOf(it.width, it.height) == edge }
            .maxByOrNull { it.width.toLong() * it.height }?.url else item.directUrl
        val url = served?.takeIf(::validImage) ?: throw AppError.ExternalAccessBlocked("pinterest-image-origin")
        val job = currentCoroutineContext()
        val ext = java.net.URI(url).path.substringAfterLast('.').lowercase().takeIf {
            it in (if (item.isVideo) setOf("mp4") else setOf("jpg", "jpeg", "png", "webp", "gif"))
        } ?: if (item.isVideo) "mp4" else "jpg"
        val file = File(directory, "media.$ext")
        ResumableFile.downloadCancellable(client, url, file, mapOf("User-Agent" to Http.WEB_USER_AGENT),
            check = { job.ensureActive() }, acceptContentType = { it?.startsWith(if (item.isVideo) "video/" else "image/") == true }) { bytes, total ->
            if (total > 0) progress(bytes.toFloat() / total)
        }
        return file
    }

    private fun java.io.InputStream.readBytesBounded(maximum: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = read(buffer)
            if (size < 0) return out.toByteArray()
            if (out.size() + size > maximum) throw AppError.ExternalAccessBlocked("pinterest-response-size")
            out.write(buffer, 0, size)
        }
    }
}
