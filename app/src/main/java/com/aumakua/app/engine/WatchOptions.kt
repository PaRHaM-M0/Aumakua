package com.aumakua.app.engine

import org.json.JSONObject

/** Persistent selection and comparable profile values. Notes are intentionally not an option:
 * Instagram exposes them to a restricted DM audience, not as a public profile feed. */
object WatchOptions {
    val keys = listOf("avatar", "bio", "link", "username", "privacy", "stories", "posts", "highlights")
    const val DEFAULT = "posts,stories,highlights"
    fun selected(value: String) = value.split(',').filter { it in keys }.toSet()
    fun snapshot(profile: SessionApi.Profile): String = JSONObject().apply {
        put("avatar", profile.avatarUrl?.substringBefore('?').orEmpty())
        put("bio", profile.biography)
        put("link", profile.externalUrl)
        put("username", profile.username)
        put("privacy", profile.isPrivate.toString())
    }.toString()
    fun changes(before: String?, after: String, selection: String): List<String> {
        if (before == null) return emptyList()
        val old = JSONObject(before)
        val current = JSONObject(after)
        return selected(selection).filter { current.has(it) && old.optString(it) != current.optString(it) }
    }
}
