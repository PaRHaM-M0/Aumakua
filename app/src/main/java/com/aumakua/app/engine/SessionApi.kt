package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Authenticated Instagram access using the session cookies captured from the
 * official login page. Endpoints are the widely used web/mobile JSON APIs;
 * they are unofficial and may change — every failure is mapped to a typed
 * [AppError] so the UI can explain it honestly.
 */
class SessionApi(private val session: SessionStore, private val publicClient: PublicInstagramClient = PublicInstagramClient()) {

    data class Profile(
        val id: String,
        val username: String,
        val fullName: String?,
        val avatarUrl: String?,
        val isPrivate: Boolean,
        val mediaCount: Long?,
        val biography: String = "",
        val externalUrl: String = "",
        val followerCount: Long? = null,
        val followingCount: Long? = null,
        val privacyKnown: Boolean = true,
    )

    private fun requireSession(): SessionStore.Session =
        session.get() ?: throw AppError.LoginRequired

    private fun authHeaders(web: Boolean = true): Map<String, String> {
        val s = requireSession()
        session.assertRequestsAllowed()
        return buildMap {
            put("User-Agent", if (web) Http.WEB_USER_AGENT else Http.MOBILE_USER_AGENT)
            put("Cookie", s.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            put("X-CSRFToken", s.cookies["csrftoken"] ?: "")
            put("X-IG-App-Id", if (web) Http.WEB_APP_ID else Http.MOBILE_APP_ID)
            put("X-Requested-With", "XMLHttpRequest")
            put("Accept", "*/*")
            put("Accept-Language", "en-US,en;q=0.9")
        }
    }

    private fun getJson(url: String, web: Boolean = true, public: Boolean = false): JSONObject {
        val resp = try {
            Http.get(url, if (public && !session.isLoggedIn()) mapOf(
                "User-Agent" to Http.WEB_USER_AGENT, "X-IG-App-Id" to Http.WEB_APP_ID,
                "Accept" to "application/json",
            ) else authHeaders(web))
        } catch (e: AppError) {
            throw e
        } catch (t: Throwable) {
            throw AppError.fromThrowable(t)
        }
        resp.use {
            val body = it.body?.string() ?: ""
            if (!it.isSuccessful) {
                val error = AppError.fromHttp(it.code, body)
                session.recordRefusal(error, it.header("Retry-After")?.toLongOrNull())
                throw error
            }
            val json = try { JSONObject(body) } catch (e: Exception) {
                throw AppError.Unknown("non-json Instagram response")
            }
            val message = json.optString("message")
            if (json.optString("status") == "fail" || json.has("errors")) {
                val error = when {
                    message.contains("challenge_required") || json.has("challenge") -> AppError.Challenge
                    message.contains("login_required") -> AppError.LoginRequired
                    message.contains("Please wait", true) || message.contains("rate", true) -> AppError.RateLimited
                    else -> AppError.Unknown("Instagram rejected the request")
                }
                session.recordRefusal(error)
                throw error
            }
            return json
        }
    }

    // ------------------------------------------------------------------
    // Session validation / identity
    // ------------------------------------------------------------------

    /** Returns the signed-in username after validating the session. */
    fun validate(): Profile {
        val json = getJson("https://i.instagram.com/api/v1/accounts/current_user/?edit=true", web = false)
        val user = json.optJSONObject("user") ?: throw AppError.Unknown("no user in response")
        val username = user.optString("username").takeIf { it.isNotBlank() }
            ?: throw AppError.LoginRequired
        val uid = user.optString("pk").ifBlank { user.optString("id") }
        return Profile(
            id = uid,
            username = username,
            fullName = user.optString("full_name").takeIf { it.isNotBlank() },
            avatarUrl = user.optString("profile_pic_url").takeIf { it.isNotBlank() },
            isPrivate = user.optBoolean("is_private", false),
            biography = user.optString("biography"),
            externalUrl = buildList {
                user.optString("external_url").takeIf { it.isNotBlank() && it != "null" }?.let { add(it) }
                user.optJSONArray("bio_links")?.let { links ->
                    for (i in 0 until links.length()) links.optJSONObject(i)?.optString("url")
                        ?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }.distinct().sorted().joinToString("\n"),
            mediaCount = if (user.has("media_count")) user.optLong("media_count") else null,
        )
    }

    // ------------------------------------------------------------------
    // Profile / posts
    // ------------------------------------------------------------------

    private val profileCache = object : LinkedHashMap<String, Pair<Long, Profile>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Profile>>): Boolean = size > 32
    }

    @Synchronized fun profileByUsername(username: String): Profile {
        val clean = LinkParser.profileUsername(username)?.lowercase() ?: throw AppError.InvalidLink(username)
        if (!session.isLoggedIn()) return publicClient.profileMetadata(clean)
        val key = "${session.userId()}:$clean"
        val now = System.currentTimeMillis()
        profileCache[key]?.takeIf { now - it.first < 120_000 }?.let { return it.second }
        // A signed-in user must not be blocked by an anonymous bootstrap/429 first.
        val json = getJson("https://www.instagram.com/api/v1/users/web_profile_info/?username=$clean")
        val profile = ProfileParser.parse(json.optJSONObject("data")?.optJSONObject("user")
            ?: json.optJSONObject("user") ?: throw AppError.NotFound, clean)
        return enrichAvatar(profile).also { profileCache[key] = now to it }
    }

    /** Ask for returned HD versions by ID, but never discard usable metadata on failure.
     * No URL rewriting and no upscaling a thumbnail disguised as an original. */
    private fun enrichAvatar(profile: Profile): Profile {
        if (profile.id.isBlank()) return profile
        return try {
            val detailed = profileById(profile.id)
            val best = ProfileParser.avatarUrl(JSONObject()
                .put("profile_pic_url", profile.avatarUrl)
                .put("profile_pic_url_hd", detailed.avatarUrl))
            profile.copy(avatarUrl = best)
        } catch (_: AppError) { profile }
    }

    /** Explicit avatar-download enrichment, including guests. Optional HD refusal does not
     * rewrite a signed URL or manufacture a larger image. Access/private gates stay unchanged. */
    fun avatarMedia(profile: Profile): PostInfo {
        val enriched = if (profile.id.isBlank() || !profile.id.all(Char::isDigit)) profile else try {
            val root = if (session.isLoggedIn()) getJson("https://i.instagram.com/api/v1/users/${profile.id}/info/", web = false)
                else publicClient.avatarInfo(profile.id)
            val user = root.optJSONObject("user") ?: throw AppError.NotFound
            val id = user.optString("pk").ifBlank { user.optString("id") }
            if (id != profile.id) throw AppError.PublicAccessBlocked("avatar-identity-mismatch")
            val candidates = JSONObject(user.toString())
            if (candidates.optString("profile_pic_url").isBlank()) candidates.put("profile_pic_url", profile.avatarUrl)
            val url = ProfileParser.avatarUrl(candidates) ?: profile.avatarUrl
            profile.copy(avatarUrl = url)
        } catch (_: AppError) { profile }
        return ProfileMedia.avatar(enriched)
    }

    fun profileById(id: String): Profile {
        val json = getJson("https://i.instagram.com/api/v1/users/$id/info/", web = false)
        return parseProfile(json.optJSONObject("user") ?: throw AppError.NotFound, "")
    }

    private fun parseProfile(user: JSONObject, username: String): Profile = ProfileParser.parse(user, username)

    /** Recent posts of a profile (up to [limit], newest first). */
    fun recentPosts(username: String, limit: Int = 50): List<PostInfo> {
        val profile = profileByUsername(username)
        if (profile.isPrivate) {
            // Private profiles: only content the signed-in account follows.
            // The mobile feed endpoint still returns it when authorized.
            return mobileFeedPosts(profile.id, limit, username)
        }
        val json = getJson(
            "https://i.instagram.com/api/v1/users/web_profile_info/?username=${java.net.URLEncoder.encode(username, "UTF-8")}",
            public = true,
        )
        val user = json.optJSONObject("data")?.optJSONObject("user") ?: json.optJSONObject("user")
            ?: throw AppError.NotFound
        val edges = user.optJSONObject("edge_owner_to_timeline_media")?.optJSONArray("edges")
            ?: return mobileFeedPosts(profile.id, limit, username)
        if (edges.length() == 0) return emptyList()
        val out = mutableListOf<PostInfo>()
        for (i in 0 until minOf(edges.length(), limit)) {
            val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
            val code = node.optString("shortcode")
            out.add(
                EmbedResolver.nodeToPost(
                    n = node,
                    permalink = LinkParser.permalink(
                        code,
                        LinkParser.Parsed.Post.Kind.P,
                    ),
                    code = code,
                    kind = if (node.optBoolean("is_video") && node.optString("__typename") == "GraphVideo") {
                        LinkParser.Parsed.Post.Kind.REEL
                    } else {
                        LinkParser.Parsed.Post.Kind.P
                    },
                ),
            )
        }
        return out
    }

    /** Entire available profile feed, following server cursors without an app-imposed cap. */
    fun allPosts(username: String): List<PostInfo> = allPosts(profileByUsername(username))

    fun allPosts(profile: Profile): List<PostInfo> {
        if (profile.isPrivate) throw AppError.PrivateContent
        return mobileFeedPosts(profile.id, Int.MAX_VALUE, profile.username)
    }

    fun monitorPosts(profile: Profile, baseline: String?, firstCheck: Boolean): List<PostInfo> =
        mobileFeedPosts(profile.id, if (firstCheck) 50 else Int.MAX_VALUE, profile.username, baseline)

    private fun mobileFeedPosts(userId: String, limit: Int, username: String, stopAt: String? = null): List<PostInfo> {
        val out = mutableListOf<PostInfo>()
        val seenMedia = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""
            val json = if (!session.isLoggedIn()) publicClient.feed(userId, cursor) else getJson(
                "https://i.instagram.com/api/v1/feed/user/$userId/?count=${minOf(limit, 50)}$suffix",
                web = false,
            )
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing feed items")
            for (i in 0 until items.length()) {
                val node = items.getJSONObject(i)
                val pk = node.optString("pk").ifBlank { node.optString("id") }
                if (!seenMedia.add(pk)) continue
                val code = node.optString("code").ifBlank {
                    runCatching { LinkParser.shortcodeFromMediaId(pk.substringBefore('_')) }.getOrDefault("")
                }
                out.add(EmbedResolver.nodeToPost(
                    n = node,
                    permalink = LinkParser.permalink(code, LinkParser.Parsed.Post.Kind.P),
                    code = code,
                    kind = LinkParser.Parsed.Post.Kind.P,
                ))
                if (out.size >= limit || (stopAt != null && (pk.substringBefore('_') == stopAt.substringBefore('_') || code == stopAt))) return out
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seenCursors)
        } while (true)
        return out
    }

    /** Full info for a single media id (multiple quality variants). */
    fun mediaInfo(mediaId: String): PostInfo {
        val json = getJson("https://i.instagram.com/api/v1/media/$mediaId/info/", web = false)
        val items = json.optJSONArray("items")
        val node = items?.optJSONObject(0) ?: json.optJSONObject("items") ?: throw AppError.NotFound
        val pk = node.optString("pk").ifBlank { node.optString("id") }
        val code = runCatching { LinkParser.shortcodeFromMediaId(pk) }.getOrDefault("")
        val ownerUsername = node.optJSONObject("user")?.optString("username") ?: ""
        val permalink = if (code.isNotEmpty()) {
            LinkParser.permalink(
                code,
                if (node.optString("media_type") == "2") {
                    LinkParser.Parsed.Post.Kind.REEL
                } else {
                    LinkParser.Parsed.Post.Kind.P
                },
            )
        } else {
            ""
        }
        return EmbedResolver.nodeToPost(
            n = node,
            permalink = permalink,
            code = code,
            kind = LinkParser.Parsed.Post.Kind.P,
        ).let { p -> if (p.ownerUsername.isBlank()) p.copy(ownerUsername = ownerUsername) else p }
    }

    /** Resolves a post by code using the authenticated path (private posts). */
    fun postByCode(code: String, kind: LinkParser.Parsed.Post.Kind): PostInfo {
        val mediaId = LinkParser.mediaIdFromShortcode(code)
        val post = mediaInfo(mediaId)
        return post.copy(permalink = LinkParser.permalink(code, kind))
    }

    // ------------------------------------------------------------------
    // Stories & highlights
    // ------------------------------------------------------------------

    data class StoryItem(
        val mediaId: String,
        val takenAt: Long?,
        val isVideo: Boolean,
        val imageUrl: String?,
        val videoUrl: String?,
        val expiry: Long?,
    )

    fun activeStories(username: String): List<StoryItem> {
        val profile = profileByUsername(username)
        if (profile.isPrivate) throw AppError.PrivateContent
        val json = if (!session.isLoggedIn()) publicClient.publicJson("/api/v1/feed/user/${profile.id}/story/") else getJson(
            "https://i.instagram.com/api/v1/feed/user/${profile.id}/story/", web = false)
        if (!json.has("reel")) throw AppError.PublicAccessBlocked("story-payload")
        val reel = json.optJSONObject("reel") ?: return emptyList()
        return parseStoryItems(reel)
    }

    fun searchUsers(query: String): List<InstagramDiscovery.User> {
        requireSession()
        val clean = query.trim().removePrefix("@").take(100)
        if (clean.length < 2) return emptyList()
        val encoded = java.net.URLEncoder.encode(clean, "UTF-8")
        return InstagramDiscovery.search(getJson(
            "https://www.instagram.com/api/v1/web/search/topsearch/?context=blended&query=$encoded&include_reel=false"))
    }

    fun followingStoryTray(): List<InstagramDiscovery.Reel> {
        requireSession()
        return InstagramDiscovery.tray(getJson("https://i.instagram.com/api/v1/feed/reels_tray/", web = false))
    }

    /** Server enforces the signed-in account's access; no public-profile privacy inference. */
    fun followedStories(userId: String): List<StoryItem> {
        requireSession()
        require(userId.isNotBlank() && userId.all(Char::isDigit))
        val root = getJson("https://i.instagram.com/api/v1/feed/user/$userId/story/", web = false)
        if (!root.has("reel")) throw AppError.PublicAccessBlocked("following-story-payload")
        return root.optJSONObject("reel")?.let { parseStoryItems(it) }.orEmpty()
    }

    private fun parseStoryItems(reel: JSONObject): List<StoryItem> {
        val items = reel.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<StoryItem>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val pk = it.optString("pk").ifBlank { it.optString("id") }
            val isVideo = it.optString("media_type") == "2"
            val image = it.optJSONObject("image_versions2")?.optJSONArray("candidates")
                ?.let { c -> (0 until c.length()).mapNotNull { j -> c.optJSONObject(j) } }
                ?.maxByOrNull { it.optLong("width").coerceIn(0, 100_000) * it.optLong("height").coerceIn(0, 100_000) }
                ?.optString("url")
            out.add(
                StoryItem(
                    mediaId = pk,
                    takenAt = if (it.has("taken_at")) it.optLong("taken_at") else null,
                    isVideo = isVideo,
                    imageUrl = image, // poster frame for both kinds
                    videoUrl = if (isVideo) {
                        it.optJSONArray("video_versions")?.optJSONObject(0)?.optString("url")
                    } else {
                        null
                    },
                    expiry = if (it.has("expiring_at")) it.optLong("expiring_at") * 1000 else null,
                ),
            )
        }
        return out
    }

    data class Highlight(val id: String, val title: String, val coverUrl: String?, val mediaCount: Int)

    fun highlights(username: String): List<Highlight> {
        val profile = profileByUsername(username)
        if (profile.isPrivate) throw AppError.PrivateContent
        val json = if (!session.isLoggedIn()) publicClient.publicJson("/api/v1/highlights/${profile.id}/highlights/") else getJson(
            "https://i.instagram.com/api/v1/highlights/${profile.id}/highlights/", web = false)
        val items = json.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<Highlight>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val id = it.optString("id").substringAfter("highlight:").substringAfter(":")
            out.add(
                Highlight(
                    id = id,
                    title = it.optString("title").ifBlank { it.optJSONObject("title")?.optString("text") ?: "" },
                    coverUrl = it.optJSONObject("cover_media")?.optJSONObject("cropped_image_version")?.optString("url")
                        ?: it.optJSONObject("cover_media")?.optString("thumbnail_src")?.takeIf { url -> url.startsWith("http") }
                        ?: it.optJSONObject("cover_media")?.optJSONObject("thumbnail_src")
                        ?.optString("url")
                        ?: it.optJSONObject("cover_media")?.optString("thumbnail_url"),
                    mediaCount = it.optInt("media_count", 0),
                ),
            )
        }
        return out
    }

    fun highlightMedia(highlightId: String): List<PostInfo> {
        val path = "/api/v1/feed/reels_media/?reel_ids=highlight:$highlightId"
        val json = if (!session.isLoggedIn()) publicClient.publicJson(path) else getJson("https://i.instagram.com$path", web = false)
        val reel = json.optJSONObject("reels")?.optJSONObject("highlight:$highlightId")
            ?: json.optJSONArray("reels_media")?.let { array ->
                (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                    .firstOrNull { it.optString("id") == "highlight:$highlightId" || it.optString("id") == highlightId }
            }
            ?: json.optJSONArray("reels")?.optJSONObject(0)
            ?: throw AppError.Unknown("Missing highlight reel")
        val items = reel.optJSONArray("items") ?: throw AppError.Unknown("Missing highlight media")
        val out = mutableListOf<PostInfo>()
        for (i in 0 until items.length()) {
            val node = items.getJSONObject(i)
            val pk = node.optString("pk").ifBlank { node.optString("id") }
            out.add(
                EmbedResolver.nodeToPost(
                    n = node,
                    permalink = "",
                    code = "",
                    kind = LinkParser.Parsed.Post.Kind.P,
                ).copy(type = PostType.HIGHLIGHT, mediaId = pk),
            )
        }
        return out
    }

    /** Converts [StoryItem] into downloadable [PostInfo] objects. */
    fun storyAsPost(username: String, story: StoryItem): PostInfo {
        val variants = story.videoUrl?.let {
            listOf(VideoVariant(it, 0, 0, null))
        } ?: emptyList()
        val item = MediaItem(
            index = 1,
            isVideo = story.isVideo,
            imageUrl = story.imageUrl,
            videoVariants = variants,
            mediaId = story.mediaId,
        )
        return PostInfo(
            mediaId = story.mediaId,
            shortcode = null,
            permalink = "",
            type = PostType.STORY,
            caption = null,
            takenAt = story.takenAt,
            receivedAt = System.currentTimeMillis(),
            ownerUsername = username,
            ownerUrl = "https://www.instagram.com/$username/",
            likeCount = null,
            commentCount = null,
            viewCount = null,
            location = null,
            taggedUsers = emptyList(),
            hashtags = emptyList(),
            items = listOf(item),
            thumbUrl = story.imageUrl,
        )
    }

    data class SavedCollection(val id: String, val name: String, val count: Int)

    fun savedCollections(): List<SavedCollection> {
        val result = mutableListOf(SavedCollection("all", "All saved", 0))
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
            val json = getJson("https://i.instagram.com/api/v1/collections/list/?collection_types=%5B%22ALL_MEDIA_AUTO_COLLECTION%22%2C%22MEDIA%22%5D&include_public_only=0&get_cover_media_lists=true$suffix", web = false)
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing saved collections")
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                val id = item.optString("collection_id")
                if (id.isNotBlank() && result.none { it.id == id }) result.add(SavedCollection(
                    id, item.optString("collection_name"), item.optInt("collection_media_count")))
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seen)
        } while (true)
        return result
    }

    fun collectionPosts(id: String): List<PostInfo> {
        val result = mutableListOf<PostInfo>()
        val seenMedia = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
            val path = if (id == "all") "feed/saved/" else "feed/collection/${java.net.URLEncoder.encode(id, "UTF-8")}/"
            val json = getJson("https://i.instagram.com/api/v1/$path?count=50$suffix", web = false)
            val items = json.optJSONArray("items") ?: throw AppError.Unknown("Missing collection items")
            for (index in 0 until items.length()) {
                val wrapper = items.getJSONObject(index)
                val node = wrapper.optJSONObject("media") ?: wrapper
                val pk = node.optString("pk").ifBlank { node.optString("id") }
                if (!seenMedia.add(pk)) continue
                val code = node.optString("code").ifBlank {
                    LinkParser.shortcodeFromMediaId(pk.substringBefore('_'))
                }
                result.add(EmbedResolver.nodeToPost(node, LinkParser.permalink(code, LinkParser.Parsed.Post.Kind.P),
                    code, LinkParser.Parsed.Post.Kind.P))
            }
            if (!json.optBoolean("more_available")) break
            cursor = nextCursor(json, seenCursors)
        } while (true)
        return result
    }

    private fun nextCursor(json: JSONObject, seen: MutableSet<String>): String =
        InstagramPagination.next(json, seen)

    /** Only notes visible in the signed-in account's Direct tray; never arbitrary public notes. */
    fun visibleNoteSnapshot(userId: String): String {
        val variables = JSONObject("""{
            "should_fetch_friend_map_user":true,"should_fetch_friend_map_entrypoint":false,
            "should_fetch_comment_info":false,"request":{"include_quicksnap_pog":false,
            "include_friend_map_pog":false,"inbox_tray_item_ids_on_client":[]},
            "is_saved_media_on_map_enabled":false,"is_location_likes_v2_enabled":true
        }""")
        val headers = authHeaders(false) + mapOf("X-FB-Friendly-Name" to "InboxTrayRequest",
            "X-Root-Field-Name" to "xdt_get_inbox_tray_items",
            "X-Client-Doc-Id" to "26838444193647008103482058049")
        val body = Http.postForm("https://i.instagram.com/graphql/query", headers, mapOf(
            "method" to "post", "pretty" to "false", "format" to "json", "server_timestamps" to "true",
            "locale" to "user", "fb_api_req_friendly_name" to "InboxTrayRequest",
            "enable_canonical_naming" to "true", "enable_canonical_variable_overrides" to "true",
            "enable_canonical_naming_ambiguous_type_prefixing" to "true",
            "variables" to variables.toString(), "client_doc_id" to "26838444193647008103482058049",
        )).use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val error = AppError.fromHttp(response.code, text)
                session.recordRefusal(error, response.header("Retry-After")?.toLongOrNull())
                throw error
            }
            text
        }
        return NotesParser.snapshot(JSONObject(body), userId)
    }
}
