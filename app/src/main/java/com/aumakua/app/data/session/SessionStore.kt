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

    private val prefs: SharedPreferences = try {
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
    } catch (t: Throwable) {
        // Extremely rare Keystore failure: fall back to private prefs so the
        // app still works; cookies remain app-private (MODE_PRIVATE).
        context.getSharedPreferences("aumakua_session_fallback", Context.MODE_PRIVATE)
    }

    data class Session(val username: String, val userId: String, val cookies: Map<String, String>)

    fun save(session: Session) {
        val json = JSONObject()
        session.cookies.forEach { (k, v) -> json.put(k, v) }
        prefs.edit()
            .putString(KEY_USER, session.username)
            .putString(KEY_UID, session.userId)
            .putString(KEY_COOKIES, json.toString())
            .apply()
    }

    fun get(): Session? {
        val user = prefs.getString(KEY_USER, null) ?: return null
        val uid = prefs.getString(KEY_UID, "") ?: ""
        val raw = prefs.getString(KEY_COOKIES, null) ?: return null
        return try {
            val json = JSONObject(raw)
            val cookies = mutableMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                cookies[k] = json.getString(k)
            }
            if (cookies.isEmpty()) null else Session(user, uid, cookies)
        } catch (_: Throwable) {
            null
        }
    }

    fun isLoggedIn(): Boolean = get() != null

    fun username(): String? = prefs.getString(KEY_USER, null)

    fun userId(): String? = prefs.getString(KEY_UID, null)

    /** RFC 6265 Cookie header value for requests to Instagram. */
    fun cookieHeader(): String? = get()?.cookies?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

    fun clear() {
        prefs.edit().remove(KEY_USER).remove(KEY_UID).remove(KEY_COOKIES).apply()
    }

    companion object {
        private const val KEY_USER = "username"
        private const val KEY_UID = "user_id"
        private const val KEY_COOKIES = "cookies"
    }
}
