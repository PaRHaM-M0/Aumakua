package com.aumakua.app.engine

import org.json.JSONObject

/** A failure of an optional place-avatar field is not failure of the post feed.
 * Every other GraphQL error, especially auth/refusal/rate errors, remains fatal.
 * Contract reviewed against TelegramSocialDownloader 3ab7a139, instagram/timeline.py.
 */
object InstagramProfileFeed {
    private const val CONNECTION = "xdt_api__v1__feed__user_timeline_graphql_connection"
    fun onlyOptionalLocationErrors(root: JSONObject): Boolean {
        val errors = root.optJSONArray("errors") ?: return false
        if (errors.length() == 0 || root.optString("status") == "fail") return false
        val connection = root.optJSONObject("data")?.optJSONObject(CONNECTION) ?: return false
        val edges = connection.optJSONArray("edges") ?: return false
        if (connection.optJSONObject("page_info")?.opt("has_next_page") !is Boolean) return false
        for (i in 0 until errors.length()) {
            val error = errors.optJSONObject(i) ?: return false
            if (error.optInt("code") == 1675004 || error.optJSONObject("extensions")?.optInt("code") == 1675004) return false
            val path = error.optJSONArray("path") ?: return false
            if (path.length() != 6 || path.optString(0) != CONNECTION || path.optString(1) != "edges" ||
                path.optString(3) != "node" || path.optString(4) != "location" || path.optString(5) != "profile_pic_url") return false
            val index = path.opt(2) as? Number ?: return false
            if (index.toDouble() != index.toInt().toDouble() || index.toInt() !in 0 until edges.length()) return false
            val node = edges.optJSONObject(index.toInt())?.optJSONObject("node") ?: return false
            if (node.optString("code").isBlank() && node.optString("shortcode").isBlank()) return false
            if (error.optString("message").contains(Regex("login_required|challenge_required|checkpoint_required|rate.?limit", RegexOption.IGNORE_CASE))) return false
        }
        return true
    }
}
