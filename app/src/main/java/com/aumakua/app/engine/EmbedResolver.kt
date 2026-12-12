package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Resolves post/reel media WITHOUT a login by fetching Instagram's public
 * embed page (/{p|reel|tv}/{code}/embed/captioned/) and extracting the media
 * JSON embedded in it. Several extraction strategies are tried in order
 * because Instagram changes page markup periodically.
 *
 * This path only ever covers content Instagram itself serves publicly.
 */
class EmbedResolver {

    data class EmbedResult(val post: PostInfo, val warnings: List<String> = emptyList())

    fun resolve(code: String, kind: LinkParser.Parsed.Post.Kind): EmbedResult {
        val permalink = LinkParser.permalink(code, kind)
        var pageHtml = ""
        val cookies = linkedMapOf<String, String>()
        var failure: AppError = AppError.Unknown("Instagram did not expose public media")
        // Public post HTML and embed HTML are independent: neither requires a saved session.
        for (url in listOf(permalink, "https://www.instagram.com" + LinkParser.embedPath(code, kind))) {
            try {
                val html = Http.get(url, mapOf(
                    "User-Agent" to Http.WEB_USER_AGENT,
                    "Accept" to "text/html,application/xhtml+xml",
                    "Accept-Language" to "en-US,en;q=0.9",
                    "X-IG-App-Id" to Http.WEB_APP_ID,
                )).use { response ->
                    response.headers.values("Set-Cookie").forEach { value ->
                        val pair = value.substringBefore(';').split('=', limit = 2)
                        if (pair.size == 2) cookies[pair[0]] = pair[1]
                    }
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw AppError.fromHttp(response.code, body)
                    body
                }
                if (url == permalink) pageHtml = html
                postFromHtml(html, code, kind)?.let { return EmbedResult(it) }
                // Do not mistake the ordinary Login link on a public page for a login wall.
                if (html.contains("content isn't available") || html.contains("Sorry, this page isn't available")) {
                    failure = AppError.Deleted
                }
            } catch (e: AppError) { failure = e }
            catch (e: Exception) { failure = AppError.fromThrowable(e) }
        }
        // Logged-out Relay request used by current public download tooling. Cookies here
        // are only anonymous response cookies from this request, never a stored user session.
        try {
            val lsd = Regex("""\["LSD",\[\],\{"token":"([^"]+)"""").find(pageHtml)?.groupValues?.get(1)
            val headers = mutableMapOf("User-Agent" to Http.WEB_USER_AGENT,
                "X-IG-App-Id" to Http.WEB_APP_ID, "Referer" to permalink,
                "X-FB-Friendly-Name" to "PolarisLoggedOutDesktopWWWPostRootContentQuery",
                "X-Requested-With" to "XMLHttpRequest")
            if (cookies.isNotEmpty()) headers["Cookie"] = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            cookies["csrftoken"]?.let { headers["X-CSRFToken"] = it }
            lsd?.let { headers["X-FB-LSD"] = it }
            val values = mutableMapOf(
                "fb_api_caller_class" to "RelayModern",
                "fb_api_req_friendly_name" to "PolarisLoggedOutDesktopWWWPostRootContentQuery",
                "server_timestamps" to "true", "doc_id" to "27130156389949648",
                "variables" to JSONObject().put("media_id", LinkParser.mediaIdFromShortcode(code)).toString())
            lsd?.let { values["lsd"] = it }
            Http.postForm("https://www.instagram.com/api/graphql", headers, values).use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw AppError.fromHttp(response.code, body)
                parseJsonOrNull(body)?.let { root ->
                    findMediaNode(root, code)?.let { media ->
                        val post = nodeToPost(media, permalink, code, kind)
                        if (post.items.isNotEmpty() && post.items.all {
                            if (it.isVideo) it.videoVariants.isNotEmpty() else !it.imageUrl.isNullOrBlank()
                        }) return EmbedResult(post)
                    }
                }
            }
        } catch (e: AppError) { failure = e }
        catch (e: Exception) { if (failure is AppError.Unknown) failure = AppError.fromThrowable(e) }
        throw failure
    }

    internal fun postFromHtml(html: String, code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo? {
        val permalink = LinkParser.permalink(code, kind)
        val node = extractMediaNode(html, code)
        if (node != null) {
            val actualCode = node.optString("shortcode").ifBlank { node.optString("code") }
            if (actualCode.isNotBlank() && actualCode != code) return null
            val post = nodeToPost(node, permalink, code, kind)
            if (post.items.isNotEmpty() && post.items.all {
                if (it.isVideo) it.videoVariants.isNotEmpty() else !it.imageUrl.isNullOrBlank()
            }) return post
        }
        // A video poster is not a downloadable reel. Never return it as the video.
        if (kind == LinkParser.Parsed.Post.Kind.REEL && !html.contains("og:video")) return null
        return ogFallback(html, permalink, code, kind)
    }

    // ------------------------------------------------------------------
    // JSON extraction strategies
    // ------------------------------------------------------------------

    private fun extractMediaNode(html: String, requestedCode: String): JSONObject? {
        // Modern Relay/data-sjs payloads, including xig_polaris_media wrappers.
        val scripts = Regex("""<script\b[^>]*type=["']application/json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (match in scripts.findAll(html)) {
            parseJsonOrNull(match.groupValues[1])?.let { findMediaNode(it, requestedCode)?.let { media -> return media } }
        }
        // Strategy 1: window._sharedData = {...};
        val shared = extractAfter(html, "window._sharedData =") ?: extractAfter(html, "window._sharedData=")
        if (shared != null) {
            parseJsonOrNull(shared)?.let { root ->
                findMediaNode(root, requestedCode)?.let { return it }
            }
        }
        // Strategy 2: escaped JSON string values (additionalDataLoaded / contextJSON).
        for (marker in listOf("\"additionalDataLoaded\"", "\"contextJSON\"", "\"graphql\"")) {
            var idx = html.indexOf(marker)
            while (idx >= 0) {
                val start = html.indexOf('"', idx + marker.length)
                if (start >= 0) {
                    val literal = readJsonStringLiteral(html, start)
                    if (literal != null) {
                        parseJsonOrNull(literal)?.let { root ->
                            findMediaNode(root, requestedCode)?.let { return it }
                        }
                        // literal may itself contain nested escaped JSON — try again
                        extractAfter(literal, "{")?.let { raw ->
                            parseJsonOrNull(raw)?.let { root ->
                                findMediaNode(root, requestedCode)?.let { return it }
                            }
                        }
                    }
                }
                idx = html.indexOf(marker, idx + marker.length)
            }
        }
        // Strategy 3: any raw {...} block after "shortcode_media"
        val smIdx = html.indexOf("shortcode_media")
        if (smIdx >= 0) {
            val brace = html.indexOf('{', smIdx)
            if (brace >= 0) {
                balancedJson(html, brace)?.let { raw ->
                    parseJsonOrNull(raw)?.let { findMediaNode(it, requestedCode) }?.let { return it }
                }
            }
        }
        return null
    }

    /** Reads a JSON string literal starting at `start` (index of the quote). */
    private fun readJsonStringLiteral(s: String, start: Int): String? {
        if (start >= s.length || s[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '\\' -> {
                    if (i + 1 >= s.length) return null
                    val n = s[i + 1]
                    when (n) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            if (i + 5 >= s.length) return null
                            val hex = s.substring(i + 2, i + 6)
                            sb.append(hex.toInt(16).toChar())
                            i += 4
                        }
                        else -> return null
                    }
                    i += 2
                }
                '"' -> {
                    sb.append(c)
                    return sb.toString()
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return null
    }

    /** Extracts a balanced JSON object starting at `from` (index of '{'). */
    private fun balancedJson(s: String, from: Int): String? {
        var depth = 0
        var inStr = false
        var escape = false
        for (i in from until s.length) {
            val c = s[i]
            if (inStr) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> inStr = false
                }
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return s.substring(from, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun extractAfter(html: String, marker: String): String? {
        val idx = html.indexOf(marker)
        if (idx < 0) return null
        val brace = html.indexOf('{', idx + marker.length)
        if (brace < 0) return null
        return balancedJson(html, brace)
    }

    private fun parseJsonOrNull(raw: String): JSONObject? = try {
        val v = JSONTokener(raw).nextValue()
        v as? JSONObject
    } catch (_: Throwable) {
        null
    }

    /** Recursively finds the node that represents the post's media. */
    private fun findMediaNode(node: Any?, requestedCode: String? = null, depth: Int = 0): JSONObject? {
        if (depth > 100) return null
        when (node) {
            is JSONObject -> {
                if (node.has("shortcode_media")) {
                    findMediaNode(node.opt("shortcode_media"), requestedCode, depth + 1)?.let { return it }
                }
                val isMedia = (node.has("display_url") || node.has("video_url") || node.has("image_versions2") ||
                    node.has("video_versions") || node.has("carousel_media")) &&
                    (node.has("id") || node.has("pk")) &&
                    (node.has("code") || node.has("shortcode") || node.has("shortcode_media") ||
                        node.has("caption") || node.has("edge_media_to_caption") ||
                        node.has("image_versions2") || node.has("carousel_media"))
                val code = node.optString("shortcode").ifBlank { node.optString("code") }
                if (isMedia && (requestedCode == null || code == requestedCode ||
                    (code.isBlank() && (node.has("owner") || node.has("user"))))) return node
                // Prefer deepest candidate: iterate keys.
                val keys = node.keys()
                while (keys.hasNext()) {
                    findMediaNode(node.opt(keys.next()), requestedCode, depth + 1)?.let { return it }
                }
            }
            is String -> if (node.trimStart().startsWith("{")) {
                parseJsonOrNull(node)?.let { findMediaNode(it, requestedCode, depth + 1)?.let { media -> return media } }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findMediaNode(node.opt(i), requestedCode, depth + 1)?.let { return it }
                }
            }
        }
        return null
    }

    private fun ogFallback(html: String, permalink: String, code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo? {
        val canonical = Regex("""<meta[^>]+property="og:url"[^>]+content="([^"]+)"""").find(html)?.groupValues?.get(1)
        if (canonical == null || (LinkParser.parse(canonical) as? LinkParser.Parsed.Post)?.code != code) return null
        val ogImage = Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"""").find(html)?.groupValues?.get(1)
            ?: return null
        val ogVideo = Regex("""<meta[^>]+property="og:video:url"[^>]+content="([^"]+)"""").find(html)?.groupValues?.get(1)
        val ogDesc = Regex("""<meta[^>]+property="og:description"[^>]+content="([^"]*)"""").find(html)?.groupValues?.get(1)
        val isVideo = ogVideo != null
        val item = MediaItem(
            index = 1,
            isVideo = isVideo,
            imageUrl = if (isVideo) null else ogImage,
            videoVariants = listOfNotNull(
                ogVideo?.let { VideoVariant(it, 0, 0, null) },
            ),
            mediaId = null,
        )
        return PostInfo(
            mediaId = null,
            shortcode = code,
            permalink = permalink,
            type = if (kind == LinkParser.Parsed.Post.Kind.REEL) PostType.REEL else PostType.POST,
            caption = ogDesc?.takeIf { it.isNotBlank() },
            takenAt = null,
            receivedAt = System.currentTimeMillis(),
            ownerUsername = "",
            ownerUrl = "",
            likeCount = null,
            commentCount = null,
            viewCount = null,
            location = null,
            taggedUsers = emptyList(),
            hashtags = emptyList(),
            items = listOf(item),
            thumbUrl = ogImage,
        )
    }

    // ------------------------------------------------------------------
    // Node → PostInfo (handles both web GraphQL and private-API shapes)
    // ------------------------------------------------------------------

    companion object {
        fun nodeToPost(
            n: JSONObject,
            permalink: String,
            code: String,
            kind: LinkParser.Parsed.Post.Kind,
            now: Long = System.currentTimeMillis(),
        ): PostInfo {
            // ---- owner ----
            val owner = n.optJSONObject("owner") ?: n.optJSONObject("user")
            val username = owner?.optString("username")
                ?: n.optJSONObject("user")?.optString("username")
                ?: ""
            val ownerId = owner?.optString("id") ?: owner?.optString("pk") ?: ""

            // ---- caption ----
            val caption = extractCaption(n)

            // ---- taken_at ----
            val takenAt = when {
                n.has("taken_at_timestamp") -> n.optLong("taken_at_timestamp")
                n.has("taken_at") -> n.optLong("taken_at")
                else -> null
            }

            // ---- counts ----
            val likeCount = when {
                n.has("edge_media_to_like") ->
                    n.getJSONObject("edge_media_to_like").optLong("count")
                n.has("like_count") -> n.optLong("like_count")
                n.has("edge_liked_by") -> n.getJSONObject("edge_liked_by").optLong("count")
                else -> null
            }
            val commentCount = when {
                n.has("edge_media_to_comment") ->
                    n.getJSONObject("edge_media_to_comment").optLong("count")
                n.has("comment_count") -> n.optLong("comment_count")
                else -> null
            }
            val viewCount = when {
                n.has("video_view_count") -> n.optLong("video_view_count")
                n.has("play_count") -> n.optLong("play_count")
                n.has("edge_media_preview_like") -> null
                else -> null
            }

            // ---- location ----
            val location = when (val loc = n.opt("location")) {
                is JSONObject -> loc.optString("name").takeIf { it.isNotBlank() }
                is String -> loc.takeIf { it.isNotBlank() }
                else -> null
            }

            // ---- id / shortcode ----
            val mediaId = when {
                n.has("id") && !n.isNull("id") -> n.getString("id")
                n.has("pk") && !n.isNull("pk") -> n.getString("pk")
                else -> runCatching { LinkParser.mediaIdFromShortcode(code) }.getOrNull()
            }
            val shortcode = when {
                n.has("shortcode") -> n.getString("shortcode")
                n.has("code") -> n.getString("code")
                else -> code
            }

            // ---- tagged users ----
            val tagged = mutableListOf<TaggedUser>()
            n.optJSONObject("edge_media_to_tagged_user")?.optJSONArray("edges")?.let { edges ->
                for (i in 0 until edges.length()) {
                    val u = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                    u.optString("username").takeIf { it.isNotBlank() }?.let {
                        tagged.add(TaggedUser(it))
                    }
                }
            }
            n.optJSONArray("usertags")?.optJSONObject(0)?.optJSONArray("in")?.let { ins ->
                for (i in 0 until ins.length()) {
                    val u = ins.optJSONObject(i)?.optJSONObject("user") ?: continue
                    u.optString("username").takeIf { it.isNotBlank() }?.let {
                        if (tagged.none { t -> t.username == it }) tagged.add(TaggedUser(it))
                    }
                }
            }

            // ---- items ----
            val items = extractItems(n)

            return PostInfo(
                mediaId = mediaId,
                shortcode = shortcode,
                permalink = permalink,
                type = when {
                    n.optString("media_type") == "2" || kind == LinkParser.Parsed.Post.Kind.REEL ->
                        PostType.REEL
                    else -> PostType.POST
                },
                caption = caption,
                takenAt = takenAt,
                receivedAt = now,
                ownerUsername = username,
                ownerUrl = if (username.isNotBlank()) "https://www.instagram.com/$username/" else "",
                likeCount = likeCount,
                commentCount = commentCount,
                viewCount = viewCount,
                location = location,
                taggedUsers = tagged,
                hashtags = extractHashtags(caption),
                items = items,
                thumbUrl = items.firstOrNull()?.let { it.imageUrl },
            )
        }

        fun extractCaption(n: JSONObject): String? {
            // Web GraphQL shape
            n.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")?.let { edges ->
                if (edges.length() > 0) {
                    edges.optJSONObject(0)?.optJSONObject("node")?.optString("text")
                        ?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
            // Private API shapes: caption.text (object) or caption (plain string)
            when (val cap = n.opt("caption")) {
                is JSONObject -> {
                    cap.optString("text").takeIf { it.isNotBlank() }?.let { return it }
                    cap.optString("caption").takeIf { it.isNotBlank() }?.let { return it }
                }
                is String -> cap.takeIf { it.isNotBlank() }?.let { return it }
            }
            // Accessibility caption as last resort (alt text, not the real caption)
            return n.optString("accessibility_caption").takeIf { it.isNotBlank() && it != "null" }
        }

        fun extractHashtags(caption: String?): List<String> {
            if (caption.isNullOrBlank()) return emptyList()
            return Regex("""#(\p{L}[\p{L}\p{N}_]*)""")
                .findAll(caption)
                .map { "#" + it.groupValues[1] }
                .distinct()
                .toList()
        }

        private fun extractItems(n: JSONObject): List<MediaItem> {
            // Carousel: private API uses carousel_media; web uses
            // edge_sidecar_to_children.edges.
            val children = mutableListOf<JSONObject>()
            n.optJSONArray("carousel_media")?.let { arr ->
                for (i in 0 until arr.length()) children.add(arr.getJSONObject(i))
            }
            n.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")?.let { edges ->
                for (i in 0 until edges.length()) {
                    edges.optJSONObject(i)?.optJSONObject("node")?.let { children.add(it) }
                }
            }
            val nodes = children.ifEmpty { listOf(n) }
            return nodes.mapIndexed { idx, node -> nodeToItem(node, idx + 1) }
        }

        private fun nodeToItem(node: JSONObject, index: Int): MediaItem {
            val mediaType = node.optString("media_type")
            val isVideo = mediaType == "2" ||
                node.has("video_url") ||
                node.optBoolean("is_video", false) ||
                node.has("video_versions")

            val imageUrl = when {
                node.has("display_url") -> node.getString("display_url")
                node.has("thumbnail_src") -> node.getString("thumbnail_src")
                node.has("image_versions2") ->
                    node.getJSONObject("image_versions2")
                        .optJSONArray("candidates")?.let { pickBestImage(it) }
                else -> null
            }

            val variants = mutableListOf<VideoVariant>()
            node.optJSONArray("video_versions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.getJSONObject(i)
                    variants.add(
                        VideoVariant(
                            url = v.getString("url"),
                            width = v.optInt("width"),
                            height = v.optInt("height"),
                            bitrate = if (v.has("bitrate")) v.getInt("bitrate") else null,
                        ),
                    )
                }
            }
            node.optString("video_url").takeIf { it.isNotBlank() && it != "null" }?.let { url ->
                if (variants.none { it.url == url }) {
                    variants.add(VideoVariant(url, node.optInt("width"), node.optInt("height"), null))
                }
            }

            val itemId = when {
                node.has("id") && !node.isNull("id") -> node.getString("id")
                node.has("pk") && !node.isNull("pk") -> node.getString("pk")
                else -> null
            }

            return MediaItem(
                index = index,
                isVideo = isVideo,
                // For videos this is the poster frame (used as grid thumbnail).
                imageUrl = imageUrl,
                videoVariants = variants,
                mediaId = itemId,
            )
        }

        private fun pickBestImage(candidates: JSONArray): String? {
            var best: Pair<Int, String>? = null
            for (i in 0 until candidates.length()) {
                val c = candidates.optJSONObject(i) ?: continue
                val url = c.optString("url").takeIf { it.isNotBlank() } ?: continue
                val w = c.optInt("width")
                if (best == null || w > best.first) best = w to url
            }
            return best?.second
        }
    }
}
