package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Login proves identity, not the privacy/profile schema of a target download. */
object LoginIdentity {
    /** @param finalUrl final URL after the verifier's fetch ("" when unknown).
     * A redirect into the login page or off instagram.com means the session was
     * not honored — classify that as LoginRequired instead of letting the raw
     * transport status surface as a retryable network failure. */
    fun parse(status: Int, body: String, expectedId: String, finalUrl: String = ""): SessionApi.Profile {
        if (finalUrl.isNotEmpty()) {
            val target = finalUrl.toHttpUrlOrNull()
                ?: throw AppError.LoginRequired
            if (!target.isHttps || (target.host != "www.instagram.com" && target.host != "instagram.com"))
                throw AppError.LoginRequired
            if (target.encodedPath.startsWith("/accounts/login") ||
                target.encodedPath.startsWith("/challenge")
            ) throw if (target.encodedPath.startsWith("/challenge")) AppError.Challenge else AppError.LoginRequired
        }
        // Instagram answers an expired/absent session with 401; without an
        // explicit mapping this fell through to Unknown, which the attempt gate
        // treats as retryable and loops on forever.
        if (status == 401) throw AppError.LoginRequired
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
            user.optString("user_id").takeIf { it.matches(Regex("[0-9]+")) }.orEmpty()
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
