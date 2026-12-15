package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject

/** Login proves identity, not the privacy/profile schema of a target download. */
object LoginIdentity {
    fun parse(status: Int, body: String, expectedId: String): SessionApi.Profile {
        // These are acting-viewer verification endpoints, not the searched
        // profile. An unsupported endpoint must never become "Content not found".
        if (status == 404 || status == 405) throw AppError.PublicAccessBlocked("viewer-verification-endpoint-unavailable")
        if (status !in 200..299) throw AppError.fromHttp(status, body)
        val root = runCatching { JSONObject(body) }.getOrElse { throw AppError.LoginRequired }
        val errors = root.optJSONArray("errors")
        if (errors != null) {
            if ((0 until errors.length()).any { index ->
                    val error = errors.optJSONObject(index)
                    error?.optInt("code") == 1675004 || error?.optJSONObject("extensions")?.optInt("code") == 1675004
                }) throw AppError.RateLimited
            throw AppError.LoginRequired
        }
        val message = root.optString("message")
        if (root.has("challenge") || message.contains("challenge_required")) throw AppError.Challenge
        if (root.optString("status") == "fail") {
            if (message.contains("wait", true) || message.contains("rate", true)) throw AppError.RateLimited
            throw AppError.LoginRequired
        }
        val user = root.optJSONObject("user") ?: root.optJSONObject("data")?.optJSONObject("user")
            ?: root.optJSONObject("form_data") ?: throw AppError.LoginRequired
        // Never fill a missing server id from ds_user_id: that would compare a cookie to itself.
        val id = ProfileParser.identity(user).ifBlank {
            user.optString("user_id").ifBlank { if (root.has("form_data")) root.optString("user_id") else "" }.takeIf { it.matches(Regex("[0-9]+")) }.orEmpty()
        }
        val username = user.optString("username")
        if (!expectedId.matches(Regex("[0-9]+")) || id != expectedId ||
            username.isBlank() || LinkParser.looksLikeUsername(username) != username) throw AppError.LoginRequired
        // current_user need not return is_private or media_count. Do not mistake that
        // for an invalid login, nor reuse this record to authorize private downloads.
        return SessionApi.Profile(id, username, user.optString("full_name"),
            ProfileParser.avatarUrl(user), user.optBoolean("is_private"), null,
            privacyKnown = user.opt("is_private") is Boolean)
    }
}
