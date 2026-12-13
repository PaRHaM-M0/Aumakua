package com.aumakua.app.ui.login

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Navigation policy, not permission to attach session headers to another origin.
 * Official pages may embed HTTPS CAPTCHA frames; blocking those breaks challenges.
 * Cross-origin frames remain isolated by Chromium and cannot read Instagram cookies.
 */
internal object LoginBrowserPolicy {
    fun blocks(url: String, mainFrame: Boolean): Boolean {
        val target = url.toHttpUrlOrNull() ?: return true
        if (!target.isHttps || target.username.isNotEmpty() || target.password.isNotEmpty()) return true
        if (!mainFrame) return false
        // The official Instagram page also offers Facebook sign-in. Cookies
        // remain isolated by Chromium; session capture still only reads Instagram.
        val official = target.host == "instagram.com" || target.host.endsWith(".instagram.com") ||
            target.host in setOf("facebook.com", "www.facebook.com", "m.facebook.com")
        return target.port != 443 || !official
    }
}
