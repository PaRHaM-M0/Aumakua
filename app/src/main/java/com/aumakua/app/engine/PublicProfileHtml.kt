package com.aumakua.app.engine

import org.json.JSONObject
import org.json.JSONTokener

/** Consumes only profile data actually served in a public page. It never infers access
 * to a feed from an avatar or rounded follower counts from a marketing description. */
object PublicProfileHtml {
    private val scripts = Regex("""<script\b[^>]*>(.*?)</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val attrs = Regex("""([\w:-]+)\s*=\s*(["'])(.*?)\2""", RegexOption.DOT_MATCHES_ALL)

    fun parse(html: String, username: String): SessionApi.Profile? {
        val node = findUser(html, username)
        if (node != null) {
            val identity = node.optString("id").ifBlank { node.optString("pk") }
            if (identity.all { it.isDigit() } && identity.isNotBlank() && node.opt("is_private") is Boolean)
                return ProfileParser.parse(node, username)
        }
        // A logged-out page may expose photo and counts but omit privacy/identity.
        // Preserve those public fields, with browsing disabled until privacy is known.
        val avatar = node?.let { ProfileParser.avatarUrl(it) }
            ?: meta(html, "og:image")?.takeIf { it.startsWith("https://") }
        val pageUrl = meta(html, "og:url")
        val isMatchingPage = pageUrl?.let { LinkParser.profileUsername(it)?.equals(username, true) } == true
        if (avatar == null || (node == null && !isMatchingPage)) return null
        fun count(field: String, edge: String): Long? =
            (node?.opt(field) ?: node?.optJSONObject(edge)?.opt("count"))?.toString()?.toLongOrNull()?.takeIf { it >= 0 }
        return SessionApi.Profile(
            id = node?.optString("id")?.takeUnless { it == "null" }.orEmpty(), username = username,
            fullName = node?.optString("full_name")?.takeIf { it.isNotBlank() }, avatarUrl = avatar,
            isPrivate = true, privacyKnown = false,
            mediaCount = count("media_count", "edge_owner_to_timeline_media"),
            biography = node?.optString("biography").orEmpty(),
            followerCount = count("follower_count", "edge_followed_by"), followingCount = count("following_count", "edge_follow"))
    }
    private fun findUser(html: String, username: String): JSONObject? {
        fun search(value: Any?): JSONObject? = PublicInstagramClient.findObject(value, {
            it.optString("username").equals(username, true) &&
                (it.has("profile_pic_url") || it.has("profile_pic_url_hd") || it.has("hd_profile_pic_url_info"))
        })
        for (script in scripts.findAll(html)) {
            val text = script.groupValues[1].trim()
            // application/json Relay scripts, legacy assignment, and escaped JSON.parse payloads.
            for (start in listOf(0, text.indexOf('{')).distinct().filter { it >= 0 }) {
                runCatching { JSONTokener(text.substring(start)).nextValue() }.getOrNull()?.let { value ->
                    search(value)?.let { return it }
                }
            }
            val encoded = Regex("""JSON\.parse\(\s*(")""").find(text)
            if (encoded != null) {
                val decoded = runCatching { JSONTokener(text.substring(encoded.groups[1]!!.range.first)).nextValue() as? String }.getOrNull()
                decoded?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() }?.let { search(it)?.let { user -> return user } }
            }
        }
        return null
    }
    private fun meta(html: String, key: String): String? {
        for (tag in Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)) {
            val pairs = attrs.findAll(tag.value).associate { it.groupValues[1].lowercase() to decode(it.groupValues[3]) }
            if (pairs["property"].equals(key, true) || pairs["name"].equals(key, true)) return pairs["content"]
        }
        return null
    }
    private fun decode(value: String): String = value.replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
