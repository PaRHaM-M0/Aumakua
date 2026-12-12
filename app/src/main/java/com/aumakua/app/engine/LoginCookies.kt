package com.aumakua.app.engine

/** CookieManager returns an HTTP cookie header, not document.cookie (HttpOnly matters). */
object LoginCookies {
    fun parse(header: String): Map<String, String> = header.split(';').mapNotNull {
        val pair = it.trim()
        val index = pair.indexOf('=')
        if (index <= 0) null else pair.substring(0, index).trim() to pair.substring(index + 1)
    }.toMap()

    fun ready(cookies: Map<String, String>): Boolean =
        !cookies["sessionid"].isNullOrBlank() && cookies["ds_user_id"]?.matches(Regex("[0-9]+")) == true
}
