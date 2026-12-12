package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

object ProfileParser {
    /** Relay's id may be opaque; pk is the actual Instagram account ID. */
    internal fun identity(user: JSONObject): String = sequenceOf("pk", "id")
        .map { user.optString(it) }.firstOrNull { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty()

    fun parse(user: JSONObject, fallback: String): SessionApi.Profile {
        val id = identity(user)
        if (id.isBlank() || !id.all { it.isDigit() } || user.opt("is_private") !is Boolean)
            throw AppError.PublicAccessBlocked("profile-identity-privacy")
        val avatar = avatarUrl(user)
        fun count(field: String, edge: String): Long? {
            val raw = if (user.has(field) && !user.isNull(field)) user.opt(field)
                else user.optJSONObject(edge)?.opt("count")
            return raw?.toString()?.toLongOrNull()?.takeIf { it >= 0 }
        }
        val links = buildList {
            user.optString("external_url").takeIf { it.startsWith("http") }?.let { add(it) }
            user.optJSONArray("bio_links")?.let { array ->
                for (i in 0 until array.length()) array.optJSONObject(i)?.optString("url")
                    ?.takeIf { it.startsWith("http") }?.let { add(it) }
            }
        }.distinct().sorted()
        return SessionApi.Profile(id, user.optString("username").ifBlank { fallback },
            user.optString("full_name").takeIf { it.isNotBlank() && it != "null" }, avatar,
            user.optBoolean("is_private"), count("media_count", "edge_owner_to_timeline_media")
                ?: count("all_media_count", "edge_owner_to_timeline_media"),
            user.optString("biography").takeUnless { it == "null" }.orEmpty(), links.joinToString("\n"),
            count("follower_count", "edge_followed_by"), count("following_count", "edge_follow"),
            avatarPixels = avatarArea(user, avatar))
    }
    /** Only rank served URLs; never edit a signed CDN URL to invent an original. */
    internal fun avatarResolutionHint(url: String): Long {
        val match = Regex("(?:^|[/_])(?:s|p)([0-9]{2,5})x([0-9]{2,5})(?:[/_.?]|$)").find(url)
        if (match != null) return match.groupValues[1].toLong() * match.groupValues[2].toLong()
        // Read the rendition tag actually served by Instagram; never rewrite the URL.
        return runCatching {
            val query = java.net.URI(url).rawQuery.orEmpty().split('&')
                .firstOrNull { it.startsWith("efg=") }?.substringAfter('=') ?: return@runCatching 0L
            val decoded = String(java.util.Base64.getDecoder().decode(java.net.URLDecoder.decode(query, "UTF-8")))
            val tag = JSONObject(decoded).optString("vencode_tag")
            val side = Regex("profile_pic\\.www\\.(\\d{2,5})\\.").find(tag)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            side * side
        }.getOrDefault(0L)
    }

    /** Retain explicit dimensions across enrichment calls instead of forgetting a known HD size. */
    internal fun avatarArea(user: JSONObject, url: String?): Long {
        if (url == null) return 0
        var area = avatarResolutionHint(url)
        fun consider(info: JSONObject?) {
            if (info?.optString("url") == url) area = maxOf(area,
                info.optLong("width").coerceIn(0, 100_000) * info.optLong("height").coerceIn(0, 100_000))
        }
        consider(user.optJSONObject("hd_profile_pic_url_info"))
        user.optJSONArray("hd_profile_pic_versions")?.let { array ->
            for (i in 0 until array.length()) consider(array.optJSONObject(i))
        }
        return area
    }

    fun avatarUrl(user: JSONObject): String? {
        data class Candidate(val url: String, val area: Long, val priority: Int)
        val candidates = mutableListOf<Candidate>()
        fun add(url: String?, area: Long = 0, priority: Int) {
            if (url?.startsWith("https://") == true) candidates.add(
                Candidate(url, maxOf(area, avatarResolutionHint(url)), priority))
        }
        fun addInfo(info: JSONObject?, priority: Int) {
            if (info != null) add(info.optString("url"),
                info.optLong("width").coerceIn(0, 100_000) * info.optLong("height").coerceIn(0, 100_000), priority)
        }
        addInfo(user.optJSONObject("hd_profile_pic_url_info"), 4)
        user.optJSONArray("hd_profile_pic_versions")?.let { versions ->
            for (i in 0 until versions.length()) addInfo(versions.optJSONObject(i), 3)
        }
        add(user.optString("profile_pic_url_hd"), priority = 2)
        add(user.optString("profile_pic_url"), priority = 0)
        return candidates.maxWithOrNull(compareBy<Candidate> {
            if (it.area > 0) it.area else if (it.priority > 0) 320L * 320 else 0L
        }.thenBy { it.priority })?.url
    }

}
