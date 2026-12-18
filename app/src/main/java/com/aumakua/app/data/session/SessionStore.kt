package com.aumakua.app.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject

/**
 * Encrypted storage for the Instagram session (cookies + identity).
 * Cookies are credentials: they are never logged, never written to
 * unencrypted storage and never sent anywhere except instagram.com /
 * i.instagram.com.
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "aumakua_session",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Exception) {
        // Fail closed: a Keystore failure must never downgrade credentials to plaintext.
        null
    }

    init {
        // Wipe the old plaintext fallback if an earlier build ever used it. Never migrate
        // unencrypted credentials back into a session without a fresh official login.
        context.deleteSharedPreferences("aumakua_session_fallback")
    }

    data class Session(val username: String, val userId: String, val cookies: Map<String, String>, val webUserAgent: String? = null)

    fun save(session: Session) {
        val json = JSONObject()
        session.cookies.forEach { (k, v) -> json.put(k, v) }
        val secure = prefs ?: throw com.aumakua.app.core.AppError.Unknown("Secure session storage unavailable")
        val written = secure.edit()
            .remove("request_pause_until").remove("request_pause_reason")
            .putString(KEY_USER, session.username)
            .putString(KEY_UID, session.userId)
            .putString(KEY_COOKIES, json.toString())
            .putString(KEY_UA, session.webUserAgent?.takeIf { it.length in 1..1024 && '\r' !in it && '\n' !in it })
            .commit()
        if (!written) throw com.aumakua.app.core.AppError.Unknown("Secure session persistence failed")
    }

    fun get(): Session? {
        val secure = prefs ?: return null
        val user = secure.getString(KEY_USER, null) ?: return null
        val uid = secure.getString(KEY_UID, "") ?: ""
        val raw = secure.getString(KEY_COOKIES, null) ?: return null
        return try {
            val json = JSONObject(raw)
            val cookies = mutableMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                cookies[k] = json.getString(k)
            }
            if (cookies.isEmpty()) null else Session(user, uid, cookies, secure.getString(KEY_UA, null))
        } catch (_: Throwable) {
            null
        }
    }

    /** Persist account-wide refusals, including across process restarts. Fresh login clears them. */
    fun assertRequestsAllowed() {
        if (System.currentTimeMillis() < (prefs?.getLong("request_pause_until", 0) ?: 0)) {
            throw when (prefs?.getString("request_pause_reason", "")) {
                "challenge" -> com.aumakua.app.core.AppError.Challenge
                "login" -> com.aumakua.app.core.AppError.LoginRequired
                else -> com.aumakua.app.core.AppError.RateLimited
            }
        }
    }

    fun recordRefusal(error: com.aumakua.app.core.AppError, retryAfter: Long? = null) {
        val reason = when (error) {
            com.aumakua.app.core.AppError.Challenge -> "challenge"
            com.aumakua.app.core.AppError.LoginRequired -> "login"
            com.aumakua.app.core.AppError.RateLimited -> "rate"
            else -> return
        }
        val until = if (reason == "rate") maxOf(prefs?.getLong("request_pause_until", 0L) ?: 0L,
            com.aumakua.app.engine.RetryAfter.deadline(retryAfter?.toString(), System.currentTimeMillis(), 900_000))
            else Long.MAX_VALUE
        prefs?.edit()?.putLong("request_pause_until", until)?.putString("request_pause_reason", reason)?.commit()
    }

    fun isLoggedIn(): Boolean = get() != null

    fun username(): String? = prefs?.getString(KEY_USER, null)

    fun userId(): String? = prefs?.getString(KEY_UID, null)

    /** RFC 6265 Cookie header value for requests to Instagram. */
    fun cookieHeader(): String? = get()?.cookies?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

    fun clear() {
        prefs?.edit()?.remove(KEY_USER)?.remove(KEY_UID)?.remove(KEY_COOKIES)?.remove(KEY_UA)
            ?.remove("request_pause_until")?.remove("request_pause_reason")?.apply()
    }

    companion object {
        private const val KEY_UA = "web_user_agent"
        private const val KEY_USER = "username"
        private const val KEY_UID = "user_id"
        private const val KEY_COOKIES = "cookies"
    }
}
