package com.aumakua.app.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Best-effort scraper for Genius's publicly rendered song pages. */
object GeniusLyricsScraper {
    data class Lyrics(val title: String, val artist: String, val songUrl: String, val text: String)

    suspend fun find(title: String, artist: String): Lyrics? = withContext(Dispatchers.IO) {
        val safeTitle = title.trim().take(200)
        if (safeTitle.isBlank()) return@withContext null
        val query = listOf(safeTitle, artist.trim().take(100)).filter(String::isNotBlank).joinToString(" ").take(300)
        val searchUrl = "https://genius.com/search?q=" +
            URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20")
        try {
            val searchPage = Jsoup.connect(searchUrl).userAgent(USER_AGENT).timeout(TIMEOUT_MS)
                .maxBodySize(MAX_BODY_BYTES).get()
            if (!isGeniusHost(searchPage.location())) return@withContext null
            val songUrl = searchPage.select("a[href]").asSequence()
                .mapNotNull { it.absUrl("href").takeIf(::isOfficialSongUrl) }
                .distinct().firstOrNull() ?: return@withContext null
            val songPage = Jsoup.connect(songUrl).userAgent(USER_AGENT).timeout(TIMEOUT_MS)
                .maxBodySize(MAX_BODY_BYTES).get()
            val finalUrl = songPage.location().takeIf(::isOfficialSongUrl) ?: return@withContext null
            val lyrics = parseLyrics(songPage.html()) ?: return@withContext null
            val pageTitle = songPage.selectFirst("h1")?.text()?.trim().orEmpty().ifBlank { safeTitle }
            Lyrics(pageTitle, artist.trim(), finalUrl, lyrics)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** Parse the public lyric containers only; no embedded scripts or metadata are treated as lyrics. */
    internal fun parseLyrics(html: String): String? = runCatching {
        val document = Jsoup.parse(html)
        document.select("script, style, button, [data-exclude-from-selection]").remove()
        document.select("[data-lyrics-container=true]").joinToString("\n\n") { container ->
            container.wholeText().replace('\u00a0', ' ')
                .lineSequence().map { it.replace(Regex("[\\t\\r ]+"), " ").trim() }
                .joinToString("\n").trim()
        }.replace(Regex("\\n{3,}"), "\n\n").trim().take(MAX_LYRICS_CHARS)
            .takeIf { it.isNotBlank() }
    }.getOrNull()

    internal fun isOfficialSongUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", true) && uri.host?.lowercase() in setOf("genius.com", "www.genius.com") &&
            uri.rawUserInfo == null && uri.port == -1 &&
            uri.rawPath.orEmpty().matches(Regex("/[^/]+-lyrics/?", RegexOption.IGNORE_CASE))
    }.getOrDefault(false)

    private fun isGeniusHost(raw: String): Boolean = runCatching {
        val uri = URI(raw)
        uri.scheme.equals("https", true) && uri.host?.lowercase() in setOf("genius.com", "www.genius.com")
    }.getOrDefault(false)

    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; Aumakua) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
    private const val TIMEOUT_MS = 12_000
    private const val MAX_BODY_BYTES = 2_000_000
    private const val MAX_LYRICS_CHARS = 100_000
}
