package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Public Pin/resource adapter. It ports gallery-dl's separate story/carousel media
 * handling into the app's ExternalMedia model; images use served URLs rather than guessed URLs.
 * yt-dlp remains a fallback for video extraction, not the board enumerator.
 */
object PinterestPublic {
    /** Independent public Pinterest cookie jar, never Instagram/account credentials. */
    private val guestCookies = object : CookieJar {
        private val cookies = mutableListOf<okhttp3.Cookie>()
        @Synchronized override fun saveFromResponse(url: okhttp3.HttpUrl, incoming: List<okhttp3.Cookie>) {
            if (url.host != "www.pinterest.com") return
            for (cookie in incoming) {
                if (cookie.domain != "pinterest.com" && cookie.domain != "www.pinterest.com") continue
                cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if (cookie.expiresAt > System.currentTimeMillis()) cookies.add(cookie)
            }
            while (cookies.size > 64) cookies.removeAt(0)
        }
        @Synchronized override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
            cookies.removeAll { it.expiresAt <= System.currentTimeMillis() }
            return if (url.host == "www.pinterest.com") cookies.filter { it.matches(url) } else emptyList()
        }
    }
    private val client = Http.client.newBuilder().cookieJar(guestCookies)
        .followRedirects(false).followSslRedirects(false).build()
    private var appVersion: String? = null
    internal fun parseAppVersion(html: String): String? {
        val data = Regex("""<script\b[^>]*\bid=["']__PWS_DATA__["'][^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return null
        return runCatching { JSONObject(data).optString("appVersion") }.getOrNull()
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,100}")) }
    }

    private val bootstrappedBoards = mutableMapOf<String, Long>()
    /** Establish the board's normal public cookies and current app version once, rather
     * than guessing a fixed frontend version for every board request. */
    @Synchronized internal fun prepareBoard(link: ServiceLinks.Link) {
        require(ServiceLinks.isPinterestBoard(link))
        val now = System.currentTimeMillis()
        if (now - (bootstrappedBoards[link.url] ?: 0L) < 300_000) return
        fun rememberAttempt() {
            bootstrappedBoards[link.url] = now
            if (bootstrappedBoards.size > 32) bootstrappedBoards.remove(bootstrappedBoards.keys.first())
        }
        try {
            client.newCall(Request.Builder().url(link.url).header("User-Agent", Http.WEB_USER_AGENT).build()).execute().use { response ->
                if (response.code == 429) throw AppError.RateLimited
                // The resource endpoints are independently callable; a blocked landing
                // page must not prevent the direct API path (gallery-dl/pinterest-dl pattern).
                if (!response.isSuccessful) {
                    rememberAttempt()
                    return
                }
                val html = response.body?.byteStream()?.use { it.readBytesBounded(8 * 1024 * 1024) }?.toString(Charsets.UTF_8)
                if (html != null) parseAppVersion(html)?.let { appVersion = it }
                rememberAttempt()
            }
        } catch (e: AppError.RateLimited) {
            throw e
        } catch (_: AppError.Network) {
            rememberAttempt()
        } catch (_: java.io.IOException) {
            rememberAttempt()
        }
    }

    fun imageMetadata(url: String): List<ExternalMedia>? {
        val id = java.net.URI(url).path.substringAfter("/pin/").substringBefore('/').substringAfterLast("--")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.InvalidLink("pinterest-pin-id")
        val data = resource("Pin", JSONObject().put("id", id).put("field_set_key", "detailed"))
            .optJSONObject("data") ?: throw AppError.ExternalAccessBlocked("pinterest-pin-data-missing")
        return parseFeedMedia(data, id)
    }

    @Synchronized internal fun resource(name: String, options: JSONObject): JSONObject {
        require(name in setOf("Board", "BoardFeed", "Pin", "BoardSections", "BoardSectionPins"))
        val source = if (name == "Pin") {
            val id = options.getString("id")
            require(id.matches(Regex("[0-9]+")))
            "/pin/$id/"
        } else if (name == "BoardSectionPins") {
            "/board/section/${options.getString("section_id")}/"
        } else options.optString("board_url").takeIf { it.matches(Regex("/[\\p{L}\\p{N}_-]+/[\\p{L}\\p{N}_-]+/")) }
            ?: if (name == "Board") "/${options.getString("username")}/${options.getString("slug")}/" else "/"
        // Like gallery-dl, call the resource API directly: a redirected/blocked
        // HTML landing page must not prevent an otherwise available public API.
        if (guestCookies.loadForRequest("https://www.pinterest.com/".toHttpUrl()).none { it.name == "csrftoken" }) {
            val csrf = java.util.UUID.randomUUID().toString().replace("-", "")
            guestCookies.saveFromResponse("https://www.pinterest.com/".toHttpUrl(), listOf(
                okhttp3.Cookie.Builder().name("csrftoken").value(csrf).domain("pinterest.com").path("/").secure().build()))
        }
        val endpoint = "https://www.pinterest.com/resource/${name}Resource/get/".toHttpUrl().newBuilder()
            .addQueryParameter("source_url", source)
            .addQueryParameter("data", JSONObject().put("options", options).put("context", JSONObject()).toString()).build()
        val request = Request.Builder().url(endpoint).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Accept", "application/json, text/javascript, */*, q=0.01")
            .apply {
                header("X-App-Version", appVersion ?: "a89153f")
                guestCookies.loadForRequest(endpoint).firstOrNull { it.name == "csrftoken" }
                    ?.let { header("X-CSRFToken", it.value) }
            }
            .header("Referer", "https://www.pinterest.com$source".toHttpUrl().toString())
            .header("X-Requested-With", "XMLHttpRequest").header("X-Pinterest-AppState", "active")
            .header("Sec-Fetch-Dest", "empty").header("Sec-Fetch-Mode", "cors").header("Sec-Fetch-Site", "same-origin")
            .header("X-Pinterest-PWS-Handler", if (name == "Board") "www/[username]/[slug].js" else "www/pin/[id].js").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw resourceHttpFailure(response.code)
            val body = response.body ?: throw AppError.Network
            val text = body.byteStream().use { it.readBytesBounded(16 * 1024 * 1024) }.toString(Charsets.UTF_8)
            return parseResourceEnvelope(JSONObject(text))
        }
    }

    internal fun widgetPins(boardUrl: String, expectedId: String): List<JSONObject> {
        val root = widgetRoot(boardUrl)
        val ids = parseWidgetIds(root, expectedId).toSet()
        val pins = root.getJSONObject("data").getJSONArray("pins")
        return (0 until pins.length()).map { pins.getJSONObject(it) }.filter { it.optString("id") in ids }.distinctBy { it.getString("id") }
    }

    /** Independent public embed listing. Its count and exact board path must be
     * available before it can replace a small full board; never truncate large boards. */
    internal fun widgetRoot(boardUrl: String): JSONObject {
        val parsed = ServiceLinks.parse(boardUrl)?.takeIf { ServiceLinks.isPinterestBoard(it) }
            ?: throw AppError.InvalidLink("pinterest-widget-board")
        val path = java.net.URI(parsed.url).path.trim('/')
        val request = Request.Builder().url("https://widgets.pinterest.com/v3/pidgets/boards/$path/pins/")
            .header("User-Agent", Http.WEB_USER_AGENT).header("Referer", parsed.url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val text = response.body?.byteStream()?.use { it.readBytesBounded(4 * 1024 * 1024) }?.toString(Charsets.UTF_8)
                ?: throw AppError.Network
            return JSONObject(text)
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

    internal fun resourceHttpFailure(status: Int): AppError = when (status) {
        404 -> AppError.NotFound
        429 -> AppError.RateLimited
        in 400..599 -> AppError.ExternalAccessBlocked("pinterest-resource-http-$status")
        else -> AppError.ExternalAccessBlocked("pinterest-resource-http-unexpected")
    }

    internal fun parseResourceEnvelope(envelope: JSONObject): JSONObject {
        val response = envelope.optJSONObject("resource_response")
            ?: throw AppError.ExternalAccessBlocked("pinterest-resource-missing")
        response.optJSONObject("error")?.let { error ->
            when (error.optInt("http_status")) {
                404 -> throw AppError.NotFound
                429 -> throw AppError.RateLimited
                else -> throw AppError.ExternalAccessBlocked("pinterest-resource-denied")
            }
        }
        if (response.optString("status") in setOf("failure", "error"))
            throw AppError.ExternalAccessBlocked("pinterest-resource-denied")
        // Pinterest uses both legacy singular bookmark and arrays in the full envelope.
        // Do not discard resource.options when unwrapping resource_response.
        if (!response.has("bookmarks")) {
            val bookmarks = envelope.optJSONObject("resource")?.optJSONObject("options")?.optJSONArray("bookmarks")
            if (bookmarks != null) response.put("bookmarks", JSONArray(bookmarks.toString()))
        }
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
        val candidates = images.keys().asSequence().mapNotNull { key -> images.optJSONObject(key)?.let { key to it } }
            .filter { (_, rendition) -> validImage(rendition.optString("url")) }
        val ordered = candidates.sortedByDescending { (_, rendition) ->
            rendition.optLong("width").coerceIn(0, 100_000) * rendition.optLong("height").coerceIn(0, 100_000)
        }.toList()
        val image = ordered.firstOrNull() ?: throw AppError.NotFound
        val preview = ordered.filter { (_, rendition) ->
            !java.net.URI(rendition.getString("url")).path.startsWith("/originals/")
        }.minByOrNull { (_, rendition) ->
            rendition.optLong("width").coerceIn(0, 100_000) * rendition.optLong("height").coerceIn(0, 100_000)
        } ?: image
        val explicitTitle = data.optString("title").takeIf { it.isNotBlank() && it != "null" }
        val (pinOwner, ownerSource) = ownerWithSource(data)
        val description = data.optString("description").takeIf { it.isNotBlank() && it != "null" }
        val sources = mapOf(
            "title" to if (explicitTitle != null) "pinterest.pin.title" else "unavailable:pinterest.pin.title-empty",
            "owner" to ownerSource,
            "caption" to if (description != null) "pinterest.pin.description" else "unavailable:pinterest.pin.description-empty",
            "cover" to "pinterest.pin.images.${safeRenditionKey(image.first)}.url",
            "thumbnail" to "pinterest.pin.images.${safeRenditionKey(preview.first)}.url",
            "imageRenditions" to "pinterest.pin.images",
        )
        return listOf(ExternalMedia(id = id, title = explicitTitle ?: "Pinterest $id",
            owner = pinOwner,
            thumbnail = preview.second.getString("url"), formats = emptyList(), hasAudio = false, isVideo = false,
            directUrl = image.second.getString("url"), caption = description,
            imageRenditions = ordered.map { (_, rendition) ->
                ExternalImage(rendition.getString("url"), rendition.optInt("width"), rendition.optInt("height"))
            }.distinctBy { it.url }, metadataSources = sources))
    }

    /** Use the actual feed payload: opaque IDs cannot be resolved through PinResource. */
    internal fun parseFeedMedia(data: JSONObject, id: String): List<ExternalMedia>? {
        if (data.optString("id") != id) throw AppError.ExternalAccessBlocked("pinterest-id-mismatch")
        val story = data.optJSONObject("story_pin_data")?.optJSONArray("pages")
        if (story != null && story.length() > 0) {
            val result = mutableListOf<ExternalMedia>()
            for (page in 0 until story.length()) {
                val node = story.optJSONObject(page) ?: throw AppError.ExternalAccessBlocked("pinterest-story-page-missing")
                val blocks = node.optJSONArray("blocks") ?: org.json.JSONArray().put(node)
                for (block in 0 until blocks.length()) {
                    val node = blocks.optJSONObject(block) ?: continue
                    val video = node.optJSONObject("video")
                    val image = node.optJSONObject("image")
                    if (video == null && image == null) continue // text/decoration, not media
                    val child = JSONObject().put("id", "$id:$page:$block")
                        .put("title", data.optString("title")).put("description", data.optString("description"))
                        .put("closeup_attribution", data.optJSONObject("closeup_attribution"))
                    if (video != null) child.put("videos", video)
                    else child.put("images", image?.optJSONObject("images") ?: JSONObject().put("orig", image))
                    result += parseFeedMedia(child, child.getString("id"))
                        ?: throw AppError.ExternalAccessBlocked("pinterest-story-media-unavailable")
                }
            }
            if (result.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-story-empty")
            val pinCover = cover(data)
            return result.map { it.copy(pinImageKey = imageKey(pinCover), thumbnail = it.thumbnail ?: pinCover) }
        }
        data.optJSONObject("carousel_data")?.optJSONArray("carousel_slots")?.let { slots ->
            if (slots.length() == 0) throw AppError.ExternalAccessBlocked("pinterest-carousel-empty")
            val pinCover = cover(data)
            return (0 until slots.length()).mapNotNull { index ->
                val slot = slots.optJSONObject(index)
                    ?: throw AppError.ExternalAccessBlocked("pinterest-carousel-slot-invalid")
                val slotId = slot.optString("id").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,100}")) }
                    ?: index.toString()
                val childId = "$id:carousel:$slotId"
                val slotVideo = slot.optJSONObject("videos") ?: slot.optJSONObject("video")
                if (slotVideo != null) {
                    val videoData = if (slotVideo.has("video_list")) slotVideo
                        else JSONObject().put("video_list", slotVideo)
                    val child = JSONObject().put("id", childId).put("title", data.optString("title"))
                        .put("description", data.optString("description")).put("videos", videoData)
                    parseFeedMedia(child, childId)
                        ?.map { it.copy(pinImageKey = imageKey(pinCover), thumbnail = it.thumbnail ?: pinCover) }
                        ?: throw AppError.ExternalAccessBlocked("pinterest-carousel-video-unavailable")
                } else {
                    val images = slot.optJSONObject("images")
                        ?: throw AppError.ExternalAccessBlocked("pinterest-carousel-image-unavailable")
                    val child = JSONObject().put("id", childId).put("title", data.optString("title"))
                        .put("description", data.optString("description")).put("images", images)
                    (parseImages(child, childId) ?: throw AppError.ExternalAccessBlocked("pinterest-carousel-image-unavailable"))
                        .map { it.copy(pinImageKey = imageKey(pinCover), thumbnail = it.thumbnail ?: pinCover) }
                }
            }.flatten()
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

    private fun owner(data: JSONObject): String = ownerWithSource(data).first

    private fun ownerWithSource(data: JSONObject): Pair<String, String> {
        val fields = listOf("closeup_attribution", "native_creator", "pinner", "origin_pinner")
        for (field in fields) {
            val username = data.optJSONObject(field)?.optString("username")
                ?.takeIf { it.isNotBlank() && it != "null" && !it.all(Char::isDigit) }
            if (username != null) return username to "pinterest.pin.$field.username"
        }
        return "" to "unavailable:pinterest.pin.owner-empty"
    }

    private fun safeRenditionKey(value: String): String =
        value.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,32}")) } ?: "rendition"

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
        // Use exactly the same rendition the engine classified as progressive vs HLS.
        val served = if (item.isVideo) servedVideo(item, edge) else item.directUrl
        val choices = (if (item.isVideo) listOfNotNull(served) else
            PinterestImageQuality.downloadCandidates(item)).filter(::validImage).distinct()
        if (choices.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-image-origin")
        val job = currentCoroutineContext()
        var refusal: AppError? = null
        for ((index, url) in choices.withIndex()) {
            val ext = java.net.URI(url).path.substringAfterLast('.').lowercase().takeIf {
                it in (if (item.isVideo) setOf("mp4") else setOf("jpg", "jpeg", "png", "webp", "gif"))
            } ?: if (item.isVideo) "mp4" else "jpg"
            val file = File(directory, "media.$ext")
            try {
                ResumableFile.downloadCancellable(client, url, file,
                    mapOf("User-Agent" to Http.WEB_USER_AGENT, "Referer" to "https://www.pinterest.com/"),
                    check = { job.ensureActive() }, acceptContentType = { it?.startsWith(if (item.isVideo) "video/" else "image/") == true }) { bytes, total ->
                    if (total > 0) progress(bytes.toFloat() / total)
                }
                return file
            } catch (e: AppError) {
                // Live story-image payloads advertise originals which answer 403 while
                // their explicitly served 1200px rendition answers 200. A hash-preserving
                // CDN original candidate is not assumed to exist; retain served fallback.
                // Never fall back to a video cover or retry a rate limit.
                if (item.isVideo || !canTryNextImage(e) || index == choices.lastIndex) throw e
                refusal = e
            }
        }
        throw refusal ?: AppError.NotFound
    }

    internal fun canTryNextImage(error: AppError): Boolean = error == AppError.NotFound ||
        error is AppError.Unknown && error.raw in setOf("HTTP 403", "HTTP 410")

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
