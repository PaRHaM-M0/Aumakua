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
class SessionApi(private val session: SessionStore) {

    data class Profile(
        val id: String,
        val username: String,
        val fullName: String?,
        val avatarUrl: String?,
        val isPrivate: Boolean,
        val mediaCount: Long?,
    )

    private fun requireSession(): SessionStore.Session =
        session.get() ?: throw AppError.LoginRequired

    private fun authHeaders(web: Boolean = true): Map<String, String> {
        val s = requireSession()
        return buildMap {
            put("User-Agent", Http.WEB_USER_AGENT)
            put("Cookie", s.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            put("X-CSRFToken", s.cookies["csrftoken"] ?: "")
            put("X-IG-App-Id", if (web) Http.WEB_APP_ID else Http.MOBILE_APP_ID)
            put("X-Requested-With", "XMLHttpRequest")
            put("Accept", "*/*")
            put("Accept-Language", "en-US,en;q=0.9")
        }
    }

    private fun getJson(url: String, web: Boolean = true): JSONObject {
        val resp = try {
            Http.get(url, authHeaders(web))
        } catch (e: AppError) {
            throw e
        } catch (t: Throwable) {
            throw AppError.fromThrowable(t)
        }
        resp.use {
            val body = it.body?.string() ?: ""
            if (!it.isSuccessful) throw AppError.fromHttp(it.code, body)
            // Instagram often returns 200 with an error payload.
            if (body.contains("\"status\":\"fail\"") ||
                body.contains("login_required") ||
                body.contains("challenge_required")
            ) {
                throw when {
                    body.contains("challenge_required") -> AppError.Challenge
                    body.contains("login_required") -> AppError.LoginRequired
                    else -> AppError.fromHttp(it.code, body)
                }
            }
            return try {
                JSONObject(body)
            } catch (e: Exception) {
                throw AppError.Unknown("non-json response")
            }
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
            mediaCount = if (user.has("media_count")) user.optLong("media_count") else null,
        )
    }

    // ------------------------------------------------------------------
    // Profile / posts
    // ------------------------------------------------------------------

    fun profileByUsername(username: String): Profile {
        val json = getJson(
            "https://i.instagram.com/api/v1/users/web_profile_info/?username=$username",
        )
        val user = json.optJSONObject("data")?.optJSONObject("user")
            ?: json.optJSONObject("user")
            ?: run {
                val msg = json.optString("message")
                if (msg.contains("not found") || msg.contains("user_not_found")) {
                    throw AppError.NotFound
                }
                if (msg.isNotBlank()) throw AppError.Unknown(msg)
                throw AppError.NotFound
            }
        val id = user.optString("id").ifBlank { user.optString("pk") }
        return Profile(
            id = id,
            username = user.optString("username").ifBlank { username },
            fullName = user.optString("full_name").takeIf { it.isNotBlank() },
            avatarUrl = user.optString("profile_pic_url_hd")
                .takeIf { it.isNotBlank() }
                ?: user.optString("profile_pic_url").takeIf { it.isNotBlank() },
            isPrivate = user.optBoolean("is_private", false),
            mediaCount = user.optJSONObject("edge_owner_to_timeline_media")
                ?.optLong("count")
                ?: if (user.has("media_count")) user.optLong("media_count") else null,
        )
    }

    /** Recent posts of a profile (up to [limit], newest first). */
    fun recentPosts(username: String, limit: Int = 12): List<PostInfo> {
        val profile = profileByUsername(username)
        if (profile.isPrivate) {
            // Private profiles: only content the signed-in account follows.
            // The mobile feed endpoint still returns it when authorized.
            return mobileFeedPosts(profile.id, limit, username)
        }
        val json = getJson(
            "https://i.instagram.com/api/v1/users/web_profile_info/?username=$username",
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
    fun allPosts(username: String): List<PostInfo> =
        mobileFeedPosts(profileByUsername(username).id, Int.MAX_VALUE, username)

    private fun mobileFeedPosts(userId: String, limit: Int, username: String): List<PostInfo> {
        val out = mutableListOf<PostInfo>()
        val seenMedia = mutableSetOf<String>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val suffix = cursor?.let { "&max_id=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""
            val json = getJson(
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
                if (out.size >= limit) return out
            }
            if (!json.optBoolean("more_available")) break
            cursor = json.optString("next_max_id").takeIf { it.isNotBlank() && it != "null" }
                ?: throw AppError.Unknown("Missing feed pagination cursor")
            if (!seenCursors.add(cursor)) throw AppError.Unknown("Repeated feed pagination cursor")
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
        val json = getJson(
            "https://i.instagram.com/api/v1/feed/user/${profile.id}/story/",
            web = false,
        )
        val reel = json.optJSONObject("reel") ?: return emptyList()
        val items = reel.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<StoryItem>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val pk = it.optString("pk").ifBlank { it.optString("id") }
            val isVideo = it.optString("media_type") == "2"
            val image = it.optJSONObject("image_versions2")?.optJSONArray("candidates")
                ?.let { c -> (0 until c.length()).mapNotNull { j -> c.optJSONObject(j) } }
                ?.maxByOrNull { it.optInt("width") }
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
        val json = getJson(
            "https://i.instagram.com/api/v1/highlights/${profile.id}/highlights/",
            web = false,
        )
        val items = json.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<Highlight>()
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val id = it.optString("id").substringAfter("highlight:").substringAfter(":")
            out.add(
                Highlight(
                    id = id,
                    title = it.optString("title").ifBlank { it.optJSONObject("title")?.optString("text") ?: "" },
                    coverUrl = it.optJSONObject("cover_media")?.optJSONObject("thumbnail_src")
                        ?.optString("url")
                        ?: it.optJSONObject("cover_media")?.optString("thumbnail_url"),
                    mediaCount = it.optInt("media_count", 0),
                ),
            )
        }
        return out
    }

    fun highlightMedia(highlightId: String): List<PostInfo> {
        val json = getJson(
            "https://i.instagram.com/api/v1/feed/reels_media/?reel_ids=highlight:$highlightId",
            web = false,
        )
        val reels = json.optJSONObject("reels")
            ?: json.optJSONArray("reels")?.let { arr ->
                arr.optJSONObject(0)
            }
            ?: return emptyList()
        val key = reels.keys().let { if (it.hasNext()) it.next() else null } ?: return emptyList()
        val reel = reels.optJSONObject(key) ?: return emptyList()
        val items = reel.optJSONArray("items") ?: return emptyList()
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
}
