package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Public, site-issued CSRF session only. Never receives Instagram SessionStore/cookies.
 * Independently implemented after MIT The_Watcher3.0 blob2ef1e311 contract review.
 * The exact highlight is requested, not a different/current profile collection.
 */
class StoryNavigation(private val base: String = "https://storynavigation.com",
    private val transport: ((Request) -> Response)? = null,
    private val profileLookup: ((String) -> SessionApi.Profile)? = null) {
    private val host = base.toHttpUrl().host
    private val jar = object : CookieJar {
        private val cookies = mutableListOf<Cookie>()
        @Synchronized override fun saveFromResponse(url: HttpUrl, values: List<Cookie>) {
            if (url.host != host) return
            for (cookie in values.filter { it.domain == host }) {
                cookies.removeAll { it.name == cookie.name && it.path == cookie.path }
                if (cookie.expiresAt > System.currentTimeMillis()) cookies.add(cookie)
            }
            if (cookies.size > 64) cookies.clear()
        }
        @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
            if (url.host != host) emptyList() else cookies.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
    }
    private val client = OkHttpClient.Builder().cookieJar(jar).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(120, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS).build()

    private fun exchange(path: String, body: JSONObject? = null, csrf: String? = null): String {
        val builder = Request.Builder().url(base + path).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Origin", base).header("Referer", "$base/")
            .header("Accept", "application/json,text/html")
        if (body != null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("X-Requested-With", "XMLHttpRequest")
        if (csrf != null) builder.header("X-CSRF-TOKEN", csrf)
        val request = builder.build()
        (transport?.invoke(request) ?: client.newCall(request).execute()).use { response ->
            if (response.code == 429) throw AppError.RateLimited
            if (!response.isSuccessful) throw AppError.PublicAccessBlocked("storynav-http-${response.code}")
            val source = response.body?.source() ?: throw AppError.Network
            val buffer = okio.Buffer()
            while (buffer.size <= 3_000_000) {
                if (source.read(buffer, minOf(8192L, 3_000_001L - buffer.size)) == -1L) break
            }
            if (buffer.size > 3_000_000) throw AppError.PublicAccessBlocked("storynav-size")
            val text = buffer.readUtf8()
            if (Regex("cf-chl-|challenge-platform|<title>Just a moment", RegexOption.IGNORE_CASE).containsMatchIn(text))
                throw AppError.PublicAccessBlocked("storynav-challenge")
            return text
        }
    }

    fun highlight(id: String): List<SessionApi.StoryItem> = highlightAt(id, false)

    private fun highlightAt(id: String, currentUserPage: Boolean): List<SessionApi.StoryItem> {
        if (!id.matches(Regex("[0-9]{1,24}"))) throw AppError.InvalidLink("storynav-highlight")
        val home = Jsoup.parse(exchange("/"))
        val csrf = home.selectFirst("meta[name=csrf-token]")?.attr("content")
            ?.takeIf { it.length in 1..4096 } ?: throw AppError.PublicAccessBlocked("storynav-csrf")
        val path = if (currentUserPage) "/mystorysaver-data/get-highlight-stories" else "/get-highlight-stories"
        val payload = exchange(path, JSONObject().put("highlightId", "highlight:$id"), csrf)
        if (payload.isBlank()) throw AppError.PublicAccessBlocked("storynav-empty-playlist")
        val items = try { JSONArray(payload) }
            catch (_: org.json.JSONException) { throw AppError.PublicAccessBlocked("storynav-playlist-format") }
        return parse(items)
    }

    /** Current public user-page contract. Verify owner/privacy before requesting media. */
    private fun publicProfile(username: String): Pair<SessionApi.Profile, String> {
        if (LinkParser.looksLikeUsername(username) != username) throw AppError.InvalidLink("storynav-username")
        val page = Jsoup.parse(exchange("/en/user/$username"))
        val csrf = page.selectFirst("meta[name=csrf-token]")?.attr("content")
            ?.takeIf { it.length in 1..4096 } ?: throw AppError.PublicAccessBlocked("storynav-csrf")
        val infoText = page.getAllElements().asSequence().flatMap { it.attributes().asSequence() }
            .firstOrNull { it.key == "v-bind:user-info-prop" || it.key == ":user-info-prop" }?.value
        val missing = infoText.isNullOrBlank() || infoText.trim() in setOf("[]", "{}", "null")
        val embedded = if (missing) null else runCatching { JSONObject(infoText!!) }.getOrNull()
        if (embedded != null && !embedded.optString("username").equals(username, true)) {
            // A provider may return another account's cached page. Never accept it.
            // Independent guest metadata must bind identity AND explicit privacy;
            // every returned media owner is subsequently checked against that id.
            val verified = profileLookup?.invoke(username) ?: throw AppError.PublicAccessBlocked("storynav-owner")
            if (!verified.username.equals(username, true) || !verified.privacyKnown || verified.isPrivate ||
                !verified.id.matches(Regex("[0-9]{1,24}"))) throw AppError.PublicAccessBlocked("storynav-independent-owner")
            return verified to csrf
        }
        val info = if (missing) {
            // Reviewed app.js getUserProfile: [] is a lazy placeholder.
            val root = try { JSONObject(exchange("/mystorysaver-data/get-user-profile",
                JSONObject().put("userName", username), csrf)) }
                catch (_: org.json.JSONException) { throw AppError.PublicAccessBlocked("storynav-lazy-profile-format") }
            if (root.opt("found") != true || root.opt("isPrivate") != false)
                throw AppError.PublicAccessBlocked("storynav-lazy-profile-privacy")
            val info = root.optJSONObject("accountInfo")
                ?: throw AppError.PublicAccessBlocked("storynav-lazy-profile-missing")
            if (!info.optString("username").equals(username, true) ||
                (info.has("isPrivate") && info.opt("isPrivate") != false))
                throw AppError.PublicAccessBlocked("storynav-lazy-profile-owner")
            info
        } else {
            val info = try { JSONObject(infoText!!) }
                catch (_: org.json.JSONException) { throw AppError.PublicAccessBlocked("storynav-profile-format") }
            if (!info.optString("username").equals(username, ignoreCase = true))
                throw AppError.PublicAccessBlocked("storynav-owner")
            if (!info.has("isPrivate") || info.opt("isPrivate") != false)
                throw AppError.PublicAccessBlocked("storynav-private")
            info
        }
        val owner = info.optString("id")
        if (!owner.matches(Regex("[0-9]{1,24}"))) throw AppError.PublicAccessBlocked("storynav-owner-id")

        return SessionApi.Profile(owner, info.getString("username"), info.optString("fullName").takeIf { it.isNotBlank() },
            decode(info.optString("profilePicUrl")), false, info.optString("mediaCount").toLongOrNull(),
            biography = info.optString("biography"), followerCount = info.optString("followedByCount").toLongOrNull(),
            followingCount = info.optString("followsCount").toLongOrNull()) to csrf
    }

    fun profile(username: String): SessionApi.Profile = publicProfile(username).first

    fun stories(username: String): List<SessionApi.StoryItem> {
        val (profile, csrf) = publicProfile(username)
        val owner = profile.id
        val raw = exchange("/mystorysaver-data/get-user-last-stories",
            JSONObject().put("userName", username).put("isPrivate", false).put("instagramUserId", owner), csrf)
        val data = try { JSONObject(raw) }
            catch (_: org.json.JSONException) { throw AppError.PublicAccessBlocked("storynav-stories-format") }
        return parseStories(data.optJSONArray("lastStories")
            ?: throw AppError.PublicAccessBlocked("storynav-stories-payload"), owner)
    }

    fun highlights(username: String): List<SessionApi.Highlight> {
        val (profile, csrf) = publicProfile(username)
        val owner = profile.id
        val items = try { JSONArray(exchange("/mystorysaver-data/get-user-highlights",
            JSONObject().put("userName", username).put("userId", owner), csrf)) }
            catch (_: org.json.JSONException) { throw AppError.PublicAccessBlocked("storynav-tray-format") }
        if (items.length() > 1000) throw AppError.PublicAccessBlocked("storynav-tray-size")
        val seen = mutableSetOf<String>()
        return (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val id = item.optString("id").removePrefix("highlight:")
            if (!id.matches(Regex("[0-9]{1,24}")) || !seen.add(id))
                throw AppError.PublicAccessBlocked("storynav-tray-id")
            if ((item.has("username") && !item.optString("username").equals(username, ignoreCase = true)) ||
                (item.has("user_id") && item.optString("user_id") != owner))
                throw AppError.PublicAccessBlocked("storynav-tray-owner")
            val cover = decode(item.optString("imageThumbnail").ifBlank { item.optString("image") })
                ?: throw AppError.PublicAccessBlocked("storynav-tray-cover")
            SessionApi.Highlight(id, item.optString("title"), cover, 0)
        }
    }

    fun highlightForUser(username: String, id: String): List<SessionApi.StoryItem> {
        if (highlights(username).none { it.id == id }) throw AppError.NotFound
        return highlightAt(id, true)
    }

    fun story(username: String, id: String): SessionApi.StoryItem {
        if (!id.matches(Regex("[0-9]{1,24}"))) throw AppError.InvalidLink("storynav-story-id")
        return stories(username).singleOrNull { LinkParser.sameMediaId(it.mediaId, id) }
            ?: throw AppError.ExpiredStory
    }

    companion object {
        internal fun parseStories(items: JSONArray, owner: String): List<SessionApi.StoryItem> {
            if (items.length() > 1000) throw AppError.PublicAccessBlocked("storynav-size")
            val seen = mutableSetOf<String>()
            return (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                val rawId = item.optString("id")
                val id = rawId.substringBefore('_')
                if (!rawId.matches(Regex("[0-9]{1,24}(?:_[0-9]{1,24})?")) ||
                    item.optString("owner_id") != owner ||
                    (rawId.contains('_') && rawId.substringAfter('_') != owner) || !seen.add(id))
                    throw AppError.PublicAccessBlocked("storynav-story-identity")
                val parsed = parse(JSONArray().put(item)).single()
                val takenAt = item.optString("taken_at").toLongOrNull()?.takeIf { it > 0 } ?: parsed.takenAt
                val expiry = item.optString("expiring_at").toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
                val posterId = originalMediaId(parsed.imageUrl.orEmpty())
                if (posterId != null && posterId != id) throw AppError.PublicAccessBlocked("storynav-story-poster-id")
                parsed.copy(mediaId = id, takenAt = takenAt, expiry = expiry, providerKey = null)
            }
        }

        /** Instagram CDN poster URLs expose the original media ID in ig_cache_key.
         * Decode only reviewed CDN URLs, never infer IDs from chronology or filenames. */
        internal fun originalMediaId(url: String): String? {
            if (PublicCollections.media(url) == null) return null
            return runCatching {
                val keys = url.toHttpUrl().queryParameterValues("ig_cache_key")
                if (keys.size != 1) return null
                val encoded = keys.single()?.substringBefore('.') ?: return null
                if (encoded.length !in 1..128 || !encoded.matches(Regex("[A-Za-z0-9_=-]+"))) return null
                val value = String(java.util.Base64.getUrlDecoder().decode(encoded), Charsets.US_ASCII)
                value.takeIf { it.matches(Regex("[0-9]{1,24}(?:_[0-9]{1,24})?")) }?.substringBefore('_')
            }.getOrNull()
        }

        internal fun decode(raw: String): String? {
            if (raw.length !in 1..20000) return null
            PublicCollections.media(raw)?.let { return it }
            return runCatching {
                val decoded = String(java.util.Base64.getDecoder().decode(raw.replace('-', '+').replace('_', '/')), Charsets.UTF_8)
                PublicCollections.media(decoded)
            }.getOrNull()
        }
        internal fun parse(items: JSONArray): List<SessionApi.StoryItem> {
            if (items.length() == 0) throw AppError.NotFound
            if (items.length() > 1000) throw AppError.PublicAccessBlocked("storynav-size")
            val identities = mutableSetOf<String>()
            return (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                val video = when (item.optString("type").lowercase()) {
                    "video" -> true
                    "image", "photo" -> false
                    else -> throw AppError.PublicAccessBlocked("storynav-kind")
                }
                // A missing optional video poster must not discard a downloadable
                // video or poison the entire collection. Photos still need an image.
                val image = decode(item.optString("thumbnailUrl")) ?: if (!video) decode(item.optString("url")) else null
                val url = if (video) decode(item.optString("videoUrl")) ?: decode(item.optString("url"))
                    ?: throw AppError.PublicAccessBlocked("storynav-video")
                    else image ?: throw AppError.PublicAccessBlocked("storynav-thumbnail")
                val key = MessageDigest.getInstance("SHA-256").digest(url.substringBefore('?').toByteArray())
                    .joinToString("") { "%02x".format(it) }
                val originalId = originalMediaId(image.orEmpty())
                val identity = originalId ?: "storynav:$key"
                if (!identities.add(identity)) throw AppError.PublicAccessBlocked("storynav-duplicate-media")
                // Use original poster identity when supplied; otherwise keep an explicit
                // content key. Neither chronology nor a hash can match a requested ID.
                val numericTime = item.optString("createdTime").toLongOrNull()
                val takenAt = numericTime?.let { if (it > 1_000_000_000_000) it / 1000 else it }?.takeIf { it > 0 }
                SessionApi.StoryItem(identity, takenAt, video, image, url.takeIf { video }, null, key.takeIf { originalId == null },
                    caption = StoryText.from(item), collaborators = StoryText.collaborators(item))
            }
        }
    }
}
