package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Independent public viewer transport. No SessionStore, shared cookies, JS execution or CAPTCHA.
 * Protocol reviewed from snapinsta.im's public profile-viewer JS. Provider sessions are transient.
 * Opaque collection item identities are deliberately not presented as Instagram numeric IDs.
 */
class PublicCollections(private val base: String = "https://snapinsta.im",
    private val request: (Request) -> Response = { client.newCall(it).execute() }) {
    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).build()
        internal fun media(raw: String): String? {
            val u = raw.toHttpUrlOrNull() ?: return null
            if (!u.isHttps || u.port != 443 || u.username.isNotEmpty() || u.password.isNotEmpty()) return null
            if (!listOf("cdninstagram.com", "fbcdn.net").any { u.host == it || u.host.endsWith(".$it") }) return null
            return u.toString()
        }
        /** Reviewed site's own previewFallback: proxy `u` is a public CDN URL, not a credential.
         * Decode locally and revalidate; never request the proxy or arbitrary decoded hosts.
         */
        internal fun preview(raw: String): String? {
            media(raw)?.let { return it }
            val u = raw.toHttpUrlOrNull() ?: return null
            if (!u.isHttps || u.host != "instacdn.beubagah.com" || u.port != 443 ||
                u.username.isNotEmpty() || u.password.isNotEmpty()) return null
            val encoded = u.queryParameter("u")?.takeIf { it.length in 1..20000 } ?: return null
            return runCatching {
                val decoded = String(java.util.Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
                media(decoded)
            }.getOrNull()
        }
        private fun key(url: String): String = MessageDigest.getInstance("SHA-256")
            .digest(url.substringBefore('?').toByteArray()).joinToString("") { "%02x".format(it) }
        internal fun items(doc: Document): List<SessionApi.StoryItem> {
            val nodes = doc.select("[data-profile-play]")
            if (nodes.size > 1000) throw AppError.PublicAccessBlocked("collections-size")
            return nodes.map { node ->
                val video = when (node.attr("data-profile-play")) {
                    "video" -> true
                    "image" -> false
                    else -> throw AppError.PublicAccessBlocked("collections-kind")
                }
                val rendition = media(node.attr("data-playback-url"))
                    ?: throw AppError.PublicAccessBlocked("collections-rendition")
                val image = node.selectFirst("img")?.let { preview(it.attr("src")) }
                    ?: preview(node.attr("data-preview-src")) ?: rendition.takeUnless { video }
                val identity = key(rendition)
                SessionApi.StoryItem("viewer:$identity", null, video, image,
                    rendition.takeIf { video }, null, identity)
            }.distinctBy { it.mediaId }
        }
    }
    private data class Viewer(val username: String, val session: String, val initialHighlights: List<SessionApi.Highlight>, val initialStories: org.jsoup.nodes.Element?, val root: org.jsoup.nodes.Element)
    private fun exchange(path: String, fields: Map<String, String>, allowRetry: Boolean = true): String {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url(base + path).post(form).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Origin", base).header("Referer", "$base/")
            .header("X-Requested-With", "XMLHttpRequest").build()
        var retryDelay = 0L
        val text = request(req).use { response ->
            // The reviewed viewer protocol explicitly permits ONE local_busy retry.
            // Never retry authentication refusals, challenges or rate limits.
            val seconds = response.header("Retry-After")?.toLongOrNull()
            if (allowRetry && path == "/viewer-api" && response.code == 503 &&
                response.header("X-Viewer-Retry-Reason") == "local_busy" && seconds != null && seconds in 1..30) {
                retryDelay = seconds * 1000
                return@use null
            }
            if (response.code == 429) throw AppError.RateLimited
            // Gateway hiccups: the provider was observed serving the same
            // target healthy minutes later AND instructing `Retry-After: 60`
            // on its502s. Honor an explicit Retry-After (1-60s) once; use a
            // short fixed pause for502/504 without the header. Bare503 with
            // no instruction, refusals, challenges and rate limits never
            // retry — sustained failures still fail closed.
            if (allowRetry && response.code in 502..504) {
                val wait = response.header("Retry-After")?.toLongOrNull()
                if (wait != null && wait in 1..60) {
                    retryDelay = wait * 1000
                    return@use null
                }
                if (response.code != 503) {
                    retryDelay = 2_000
                    return@use null
                }
            }
            if (!response.isSuccessful) throw AppError.PublicAccessBlocked("collections-http-${response.code}")
            val source = response.body?.source() ?: throw AppError.Network
            val buffer = okio.Buffer()
            while (buffer.size <= 3_000_000L) {
                if (source.read(buffer, minOf(8192L, 3_000_001L - buffer.size)) == -1L) break
            }
            if (buffer.size > 3_000_000L) throw AppError.PublicAccessBlocked("collections-size")
            val text = buffer.readUtf8()
            if (text.contains("cf-chl-", true) || text.contains("<title>Just a moment", true))
                throw AppError.PublicAccessBlocked("collections-challenge")
            text
        }
        if (text != null) return text
        Thread.sleep(retryDelay)
        return exchange(path, fields, allowRetry = false)
    }
    private fun process(value: String) = Jsoup.parse(exchange("/process", mapOf("url" to value,
        "scope" to "storyDownloader", "locale" to "en", "viewerVersion" to "profile-r3")))
    private fun viewer(username: String): Viewer {
        if (LinkParser.looksLikeUsername(username) != username) throw AppError.InvalidLink("collections-username")
        val doc = process(username)
        val roots = doc.select("[data-viewer-username]")
        if (roots.size != 1 || !roots.first()!!.attr("data-viewer-username").equals(username, true))
            throw AppError.PublicAccessBlocked("collections-owner")
        val root = roots.first()!!
        val session = root.attr("data-viewer-session")
        if (session.length !in 1..8192) throw AppError.PublicAccessBlocked("collections-session")
        return Viewer(username, session, parseHighlights(root), root.selectFirst("[data-profile-section=stories]"), root)
    }

    private fun parseHighlights(page: org.jsoup.nodes.Element): List<SessionApi.Highlight> =
        page.select("[data-highlight-id]").map { node ->
            val id = node.attr("data-highlight-id")
            if (!id.matches(Regex("[0-9]{1,24}"))) throw AppError.PublicAccessBlocked("collections-highlight-id")
            SessionApi.Highlight(id, node.text().trim(), node.selectFirst("img")?.let { preview(it.attr("src")) }, 0)
        }.distinctBy { it.id }

    /** Exhaust the highlight tray's explicit cursors. Only highlight consumers
     * pay this cost: profile stories come from the section already returned on
     * the profile page, so a tray/page failure must not take them down too. */
    private fun tray(viewer: Viewer): List<SessionApi.Highlight> {
        val highlights = viewer.initialHighlights.associateBy { it.id }.toMutableMap()
        if (highlights.size > 500) throw AppError.PublicAccessBlocked("collections-size")
        var page: org.jsoup.nodes.Element = viewer.root
        val cursors = mutableSetOf<String>()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(100)
        while (true) {
            val loads = page.select("[data-profile-load=highlights]")
            if (loads.isEmpty()) break
            val next = loads.map { it.attr("data-profile-cursor") }.distinct()
            if (next.size != 1 || !cursors.add(next.single()) || cursors.size > 25 || next.single().length > 8192)
                throw AppError.PublicAccessBlocked("collections-tray-pagination")
            if (System.nanoTime() > deadline) throw AppError.Network
            val json = JSONObject(exchange("/viewer-api", mapOf("username" to viewer.username,
                "session" to viewer.session, "section" to "highlights", "highlightId" to "",
                "cursor" to next.single(), "locale" to "en", "format" to "html")))
            if (!json.has("html")) throw AppError.PublicAccessBlocked("collections-tray-payload")
            page = Jsoup.parse(json.getString("html"))
            parseHighlights(page).forEach { highlights[it.id] = it }
            if (highlights.size > 500) throw AppError.PublicAccessBlocked("collections-size")
        }
        return highlights.values.toList()
    }
    fun highlights(username: String): List<SessionApi.Highlight> = tray(viewer(username))

    fun highlight(username: String, id: String): List<SessionApi.StoryItem> {
        return collection(username, "highlight", id)
    }

    fun stories(username: String): List<SessionApi.StoryItem> = collection(username, "stories", "")

    private fun collection(username: String, section: String, id: String): List<SessionApi.StoryItem> {
        val viewer = viewer(username)
        if (section == "highlight" && tray(viewer).none { it.id == id }) throw AppError.NotFound
        val out = linkedMapOf<String, SessionApi.StoryItem>()
        val cursors = mutableSetOf<String>()
        var cursor = ""
        if (section == "stories" && viewer.initialStories != null) {
            val initial = viewer.initialStories
            items(Jsoup.parse(initial.outerHtml())).forEach { out[it.mediaId] = it }
            val loads = initial.select("[data-profile-load=stories]")
            if (out.isNotEmpty() && loads.isEmpty()) return out.values.toList()
            val next = loads.map { it.attr("data-profile-cursor") }.distinct()
            if (next.size > 1) throw AppError.PublicAccessBlocked("collections-cursor")
            cursor = next.firstOrNull().orEmpty()
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(100)
        do {
            if (System.nanoTime() > deadline) throw AppError.Network
            val json = JSONObject(exchange("/viewer-api", mapOf("username" to viewer.username,
                "session" to viewer.session, "section" to section, "highlightId" to id,
                "cursor" to cursor, "locale" to "en", "format" to "html")))
            if (!json.has("html")) throw AppError.PublicAccessBlocked("collections-payload")
            val doc = Jsoup.parse(json.getString("html"))
            items(doc).forEach { out[it.mediaId] = it }
            val next = doc.select("[data-profile-cursor]").map { it.attr("data-profile-cursor") }
                .filter { it.isNotEmpty() }.distinct()
            if (next.size > 1) throw AppError.PublicAccessBlocked("collections-cursor")
            cursor = next.firstOrNull().orEmpty()
            if (cursor.isNotEmpty() && (!cursors.add(cursor) || cursors.size > 25 || cursor.length > 8192))
                throw AppError.PublicAccessBlocked("collections-pagination")
            if (out.size > 1000) throw AppError.PublicAccessBlocked("collections-size")
        } while (cursor.isNotEmpty())
        return out.values.toList().ifEmpty { throw AppError.NotFound }
    }

    /** Direct shared highlights do not require a prior profile visit or Instagram ID lookup. */
    fun highlightLink(id: String): Pair<String, List<SessionApi.StoryItem>> {
        if (!id.matches(Regex("[0-9]{1,24}"))) throw AppError.InvalidLink("collections-highlight")
        val doc = process("https://www.instagram.com/stories/highlights/$id/")
        if (doc.select("[data-viewer-username]").isNotEmpty())
            throw AppError.PublicAccessBlocked("collections-unscoped-highlight")
        val owners = doc.select("[data-media-owner]").map { it.attr("data-media-owner") }.distinct()
        if (owners.size != 1 || LinkParser.looksLikeUsername(owners.single()) != owners.single())
            throw AppError.PublicAccessBlocked("collections-owner")
        if (doc.select("[data-profile-cursor]").any { it.attr("data-profile-cursor").isNotEmpty() })
            throw AppError.PublicAccessBlocked("collections-incomplete-highlight")
        val items = items(doc).ifEmpty { throw AppError.NotFound }
        return owners.single() to items
    }

    /** Exact-link extraction, never a tray fallback. Require one media result and matching owner.
     * The response is scoped to the requested link; provider does not independently echo its numeric ID.
     */
    fun story(username: String, id: String): SessionApi.StoryItem {
        if (LinkParser.looksLikeUsername(username) != username || !id.matches(Regex("[0-9]{1,24}")))
            throw AppError.InvalidLink("collections-story")
        val doc = try {
            process("https://www.instagram.com/stories/$username/$id/")
        } catch (error: AppError.PublicAccessBlocked) {
            // The provider's story endpoint reports a vanished link as HTTP 404.
            if (error.stage == "collections-http-404") throw AppError.ExpiredStory
            throw error
        }
        if (doc.select("[data-viewer-username]").isNotEmpty()) {
            // The provider resolved the profile but not this media: the story is
            // no longer publicly retrievable (expired or removed). Never let the
            // tray substitute for the exact link, but report the real reason.
            val resolved = doc.selectFirst("[data-viewer-username]")?.attr("data-viewer-username")
            if (resolved.equals(username, true)) throw AppError.ExpiredStory
            throw AppError.PublicAccessBlocked("collections-unscoped-story")
        }
        val owners = doc.select("[data-media-owner]").map { it.attr("data-media-owner") }.distinct()
        if (owners.size != 1 || !owners.single().equals(username, true)) throw AppError.PublicAccessBlocked("collections-owner")
        val items = items(doc)
        if (items.size != 1) throw AppError.PublicAccessBlocked("collections-ambiguous-story")
        return items.single().copy(mediaId = id, providerKey = null)
    }
}
