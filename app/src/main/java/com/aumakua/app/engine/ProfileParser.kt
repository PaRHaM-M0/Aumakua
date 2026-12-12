package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

object ProfileParser {
    fun parse(user: JSONObject, fallback: String): SessionApi.Profile {
        val id = user.optString("id").ifBlank { user.optString("pk") }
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
            user.optBoolean("is_private"), count("media_count", "edge_owner_to_timeline_media"),
            user.optString("biography").takeUnless { it == "null" }.orEmpty(), links.joinToString("\n"),
            count("follower_count", "edge_followed_by"), count("following_count", "edge_follow"))
    }
    fun avatarUrl(user: JSONObject): String? {
        val versions = user.optJSONArray("hd_profile_pic_versions")
        val info = user.optJSONObject("hd_profile_pic_url_info")
        val candidates = buildList {
            info?.let { add(it) }
            versions?.let { array -> for (i in 0 until array.length()) array.optJSONObject(i)?.let { add(it) } }
        }.filter { it.optString("url").startsWith("https://") }
        val measured = candidates.filter { it.optLong("width") > 0 && it.optLong("height") > 0 }
            .maxByOrNull { it.optLong("width") * it.optLong("height") }
        return listOf(measured?.optString("url"), info?.optString("url"),
            user.optString("profile_pic_url_hd"), candidates.firstOrNull()?.optString("url"), user.optString("profile_pic_url"))
            .firstOrNull { it?.startsWith("https://") == true }
    }

}
