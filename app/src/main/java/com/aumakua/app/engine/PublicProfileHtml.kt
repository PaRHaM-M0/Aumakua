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
            val identity = ProfileParser.identity(node)
            if (identity.all { it.isDigit() } && identity.isNotBlank() && node.opt("is_private") is Boolean)
                return ProfileParser.parse(node, username).let { profile ->
                    profile.copy(mediaCount = profile.mediaCount ?: exactPostCount(html, username))
                }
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
            id = node?.let(ProfileParser::identity).orEmpty(), username = username,
            fullName = node?.optString("full_name")?.takeIf { it.isNotBlank() }, avatarUrl = avatar,
            isPrivate = true, privacyKnown = false,
            mediaCount = count("media_count", "edge_owner_to_timeline_media")
                ?: count("all_media_count", "edge_owner_to_timeline_media") ?: exactPostCount(html, username),
            biography = node?.optString("biography").orEmpty(),
            followerCount = count("follower_count", "edge_followed_by"), followingCount = count("following_count", "edge_follow"))
    }
    internal fun exactPostCount(html: String, username: String): Long? {
        if (meta(html, "og:url")?.let(LinkParser::profileUsername)?.equals(username, true) != true) return null
        val description = meta(html, "og:description") ?: meta(html, "description") ?: return null
        return Regex("""(?:^|[·,\s])([0-9]+(?:,[0-9]{3})*)\s+[Pp]osts?\b""")
            .find(description)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
    }

    internal fun pageReference(html: String, username: String): String? {
        val user = findUser(html, username) ?: return null
        // Numeric pk is not the logged-out Relay node ID.
        return user.optString("__aumakua_page_id").takeIf { it.isNotBlank() && !it.all(Char::isDigit) && it != "null" }
    }

    /** The page's Relay ID is distinct from pk and is required ONLY for guest pagination. */
    internal fun pageFeed(html: String, username: String): Pair<String, JSONObject>? {
        val user = findUser(html, username) ?: return null
        val timeline = user.optJSONObject("polaris_ordered_timeline_connection") ?: return null
        val relayId = user.optString("__aumakua_page_id")
        return relayId.takeIf { it.isNotBlank() }?.let { it to timeline }
    }

    private fun findUser(html: String, username: String): JSONObject? {
        if (html.length > 20 * 1024 * 1024) return null
        val named = mutableListOf<JSONObject>()
        val relay = mutableListOf<JSONObject>()
        var visited = 0
        fun search(value: Any?, depth: Int = 0) {
            if (depth > 80 || ++visited > 100_000) return
            when (value) {
                is JSONObject -> {
                    if (value.optString("username").equals(username, true)) named.add(value)
                    value.optJSONObject("xig_user_by_username")?.let { node ->
                        if (node.optString("username").equals(username, true) || !node.has("username")) relay.add(node)
                    }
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
        val matchingRelay = relay.filter { it.optString("username").equals(username, true) }
        val matches = if (matchingRelay.isNotEmpty()) matchingRelay else named
        val accountId = matches.asSequence().map(ProfileParser::identity).firstOrNull { it.isNotBlank() }
        // Never merge different account IDs, even if a quoted/stale node has the same username.
        val pageIds = matchingRelay.map { it.optString("id") }.filter { it.isNotBlank() && it != "null" }.toSet()
        val partials = relay.filter { record -> !record.has("username") && accountId != null &&
            (ProfileParser.identity(record) == accountId || !record.has("pk") && record.optString("id") in pageIds) }
        val records = (matches + partials).filter { record ->
            val id = ProfileParser.identity(record)
            id.isBlank() || id == accountId || !record.has("pk") && record.optString("id") in pageIds
        }
        val identity = JSONObject()
        for (record in records) {
            val keys = record.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!record.isNull(key)) identity.put(key, record.get(key))
            }
        }
        if (records.isEmpty()) return null
        val pageId = records.asSequence().map { it.optString("id") }.firstOrNull { it.isNotBlank() && it != "null" && it != accountId }
            ?: records.asSequence().map { it.optString("id") }.firstOrNull { it.isNotBlank() && it != "null" }
        if (pageId != null) identity.put("__aumakua_page_id", pageId)
        if (accountId != null) identity.put("id", accountId).put("pk", accountId)
        if (records.any { it.opt("is_private") == true }) identity.put("is_private", true)
        val versions = org.json.JSONArray()
        for (record in records) {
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
            // Preserve dimensions through the subsequent ProfileParser pass. Reducing a
            // dimensioned candidate to a bare _hd URL would incorrectly rank it as 320px.
            put("hd_profile_pic_versions", versions)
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
