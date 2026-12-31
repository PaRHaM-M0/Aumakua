package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Parsers shared by authenticated discovery and deterministic fixtures. No inferred users. */
object InstagramDiscovery {
    data class User(val id: String, val username: String, val name: String, val avatar: String?, val followers: Long? = null,
                    val metadataSources: Map<String, String> = emptyMap())
    data class Reel(val user: User, val latestAt: Long)

    private fun user(json: JSONObject): User? {
        val idField = if (json.optString("pk").isNotBlank()) "pk" else "id"
        val id = json.optString(idField)
        val username = json.optString("username")
        if (id.isBlank() || !id.all(Char::isDigit) || LinkParser.looksLikeUsername(username) != username) return null
        val name = json.optString("full_name").takeUnless { it == "null" }.orEmpty()
        val avatar = ProfileParser.avatarUrl(json)
        val followers = (json.opt("follower_count") as? Number)?.toLong()
            ?: json.optJSONObject("edge_followed_by")?.optLong("count")
        val metadataSources = mapOf(
            "id" to "instagram.search.user.$idField",
            "username" to if (username.isNotBlank()) "instagram.search.user.username" else "unavailable:instagram.search.user.username-empty",
            "name" to if (name.isNotBlank()) "instagram.search.user.full_name" else "unavailable:instagram.search.user.full_name-empty",
            "avatar" to avatarSource(json, avatar),
            "followers" to when {
                json.opt("follower_count") is Number -> "instagram.search.user.follower_count"
                json.optJSONObject("edge_followed_by")?.has("count") == true -> "instagram.search.user.edge_followed_by.count"
                else -> "unavailable:instagram.search.user.followers-empty"
            },
        )
        return User(id, username, name, avatar, followers, metadataSources)
    }

    private fun avatarSource(json: JSONObject, avatar: String?): String {
        if (avatar == null) return "unavailable:instagram.search.user.avatar-empty"
        val info = json.optJSONObject("hd_profile_pic_url_info")
        if (info?.optString("url") == avatar) return "instagram.search.user.hd_profile_pic_url_info.url"
        json.optJSONArray("hd_profile_pic_versions")?.let { versions ->
            if ((0 until versions.length()).any { versions.optJSONObject(it)?.optString("url") == avatar })
                return "instagram.search.user.hd_profile_pic_versions.url"
        }
        if (json.optString("profile_pic_url_hd") == avatar) return "instagram.search.user.profile_pic_url_hd"
        if (json.optString("profile_pic_url") == avatar) return "instagram.search.user.profile_pic_url"
        return "unavailable:instagram.search.user.avatar-source-unmatched"
    }

    fun search(root: JSONObject): List<User> = AccountSearch.rank(users(root))
    fun users(root: JSONObject): List<User> {
        val users = root.optJSONArray("users") ?: root.optJSONObject("data")
            ?.optJSONObject("xdt_api__v1__fbsearch__topsearch_connection")?.optJSONArray("users")
            ?: root.optJSONObject("data")?.optJSONObject("xdt_api__v1__fbsearch__non_profiled_serp")?.optJSONArray("users") ?: throw AppError.PublicAccessBlocked("search-payload")
        return (0 until users.length()).mapNotNull { i ->
            users.optJSONObject(i)?.let { user(it.optJSONObject("user") ?: it) }
        }.distinctBy { it.id }
    }

    /** Sort by actual latest story timestamp, never Instagram's relevance order. */
    fun tray(root: JSONObject): List<Reel> {
        val tray = root.optJSONArray("tray") ?: throw AppError.PublicAccessBlocked("story-tray-payload")
        return (0 until tray.length()).mapNotNull { i ->
            val reel = tray.optJSONObject(i) ?: return@mapNotNull null
            val owner = reel.optJSONObject("user")?.let { user(it) } ?: return@mapNotNull null
            val latest = reel.optLong("latest_reel_media")
            if (latest <= 0) null else Reel(owner, latest)
        }.distinctBy { it.user.id }.sortedByDescending { it.latestAt }
    }
}
