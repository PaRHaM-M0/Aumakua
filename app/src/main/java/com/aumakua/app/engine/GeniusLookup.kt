package com.aumakua.app.engine

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * No Genius API client token or lyrics license is configured in this build. This helper only creates
 * an official search URL; it never makes an API request, fetches page content, or parses lyrics.
 */
object GeniusLookup {
    fun searchUrl(title: String, artist: String): String? {
        val safeTitle = title.trim().take(200)
        if (safeTitle.isBlank()) return null
        val query = listOf(safeTitle, artist.trim().take(100)).filter(String::isNotBlank)
            .joinToString(" ").take(300)
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return "https://genius.com/search?q=$encoded"
    }

    fun isOfficialSearchUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme == "https" && uri.host.equals("genius.com", ignoreCase = true) &&
            uri.rawUserInfo == null && uri.port == -1 && uri.rawPath == "/search" &&
            uri.rawQuery?.startsWith("q=") == true
    }.getOrDefault(false)
}
