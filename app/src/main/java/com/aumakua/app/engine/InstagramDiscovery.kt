package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Parsers shared by authenticated discovery and deterministic fixtures. No inferred users. */
object InstagramDiscovery {
    data class User(val id: String, val username: String, val name: String, val avatar: String?, val followers: Long? = null)
    data class Reel(val user: User, val latestAt: Long)

    private fun user(json: JSONObject): User? {
        val id = json.optString("pk").ifBlank { json.optString("id") }
        val username = json.optString("username")
        if (id.isBlank() || !id.all(Char::isDigit) || LinkParser.looksLikeUsername(username) != username) return null
        return User(id, username, json.optString("full_name").takeUnless { it == "null" }.orEmpty(), ProfileParser.avatarUrl(json), (json.opt("follower_count") as? Number)?.toLong()
            ?: json.optJSONObject("edge_followed_by")?.optLong("count"))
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
