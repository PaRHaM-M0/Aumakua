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
            id = node?.optString("id")?.takeUnless { it == "null" }.orEmpty()
                .ifBlank { node?.optString("pk").orEmpty() }.takeIf { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty(), username = username,
            fullName = node?.optString("full_name")?.takeIf { it.isNotBlank() }, avatarUrl = avatar,
            isPrivate = true, privacyKnown = false,
            mediaCount = count("media_count", "edge_owner_to_timeline_media"),
            biography = node?.optString("biography").orEmpty(),
            followerCount = count("follower_count", "edge_followed_by"), followingCount = count("following_count", "edge_follow"))
    }
    private fun findUser(html: String, username: String): JSONObject? {
        val matches = mutableListOf<JSONObject>()
        fun search(value: Any?, depth: Int = 0) {
            if (depth > 80) return
            when (value) {
                is JSONObject -> {
                    if (value.optString("username").equals(username, true) &&
                        ProfileParser.avatarUrl(value) != null) matches.add(value)
                    val keys = value.keys()
                    while (keys.hasNext()) search(value.opt(keys.next()), depth + 1)
                }
                is org.json.JSONArray -> for (i in 0 until value.length()) search(value.opt(i), depth + 1)
            }
        }
        for (script in scripts.findAll(html)) {
            val text = script.groupValues[1].trim()
            // application/json Relay scripts, legacy assignment, and escaped JSON.parse payloads.
            for (start in listOf(0, text.indexOf('{')).distinct().filter { it >= 0 }) {
                runCatching { JSONTokener(text.substring(start)).nextValue() }.getOrNull()?.let { value ->
                    search(value)
                }
            }
            val encoded = Regex("""JSON\.parse\(\s*(")""").find(text)
            if (encoded != null) {
                val decoded = runCatching { JSONTokener(text.substring(encoded.groups[1]!!.range.first)).nextValue() as? String }.getOrNull()
                decoded?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() }?.let { search(it) }
            }
        }
        val identity = matches.firstOrNull {
            it.opt("is_private") is Boolean && it.optString("id").ifBlank { it.optString("pk") }.let { id ->
                id.isNotBlank() && id.all(Char::isDigit)
            }
        } ?: matches.firstOrNull() ?: return null
        // Merge only the avatar across records for the exact same account. Preserve privacy
        // and identity from a complete record, not a recommendation or quoted account.
        val versions = org.json.JSONArray()
        for (record in matches) {
            record.optJSONObject("hd_profile_pic_url_info")?.let { versions.put(it) }
            record.optJSONArray("hd_profile_pic_versions")?.let { array ->
                for (i in 0 until array.length()) array.optJSONObject(i)?.let { versions.put(it) }
            }
            for (key in listOf("profile_pic_url_hd", "profile_pic_url")) {
                val url = record.optString(key)
                if (url.startsWith("https://")) {
                    val area = ProfileParser.avatarResolutionHint(url)
                    val side = if (area > 0) kotlin.math.sqrt(area.toDouble()).toLong()
                        else if (key.endsWith("_hd")) 320L else 0L
                    versions.put(JSONObject().put("url", url).put("width", side).put("height", side))
                }
            }
        }
        val avatar = ProfileParser.avatarUrl(JSONObject().put("hd_profile_pic_versions", versions))
        return JSONObject(identity.toString()).apply {
            if (avatar != null) put("profile_pic_url_hd", avatar)
            remove("hd_profile_pic_versions")
            remove("hd_profile_pic_url_info")
        }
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
