package com.aumakua.app.engine

import android.content.Context
import kotlinx.coroutines.*
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Discovery is never evidence of permission, full-track availability or bitrate. */
object MusicSearch {
    enum class Service { SOUNDCLOUD, DEEZER, SPOTIFY }
    data class Track(val service: Service, val id: String, val title: String, val artist: String,
        val cover: String?, val url: String, val previewUrl: String? = null, val previewAdvertised: Boolean = previewUrl != null,
        val previewHost: String? = null, val previewRejected: String? = null)
    data class Result(val service: Service, val tracks: List<Track>, val issue: String? = null)
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).callTimeout(25, TimeUnit.SECONDS).build()

    fun linkService(input: String): Service? = runCatching {
        val uri = URI(input.trim())
        if (uri.scheme !in setOf("https", "http") || uri.userInfo != null || uri.port != -1) return null
        when (uri.host?.lowercase()) {
            "soundcloud.com", "www.soundcloud.com", "m.soundcloud.com" -> Service.SOUNDCLOUD
            "deezer.com", "www.deezer.com" -> Service.DEEZER
            "open.spotify.com" -> Service.SPOTIFY
            else -> null
        }
    }.getOrNull()

    suspend fun search(context: Context, input: String): List<Result> = supervisorScope {
        val query = input.trim().take(300)
        require(query.isNotBlank())
        val linked = linkService(query)
        (if (linked != null) listOf(linked) else Service.entries).map { service -> async {
            try {
                when (service) {
                    Service.SOUNDCLOUD -> Result(service, ExternalEngine.searchSoundCloud(context, query))
                    Service.DEEZER -> Result(service, withContext(Dispatchers.IO) { deezer(query, linked != null) })
                    Service.SPOTIFY -> Result(service, emptyList(), "spotify-authorization-required")
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Result(service, emptyList(), "music-provider-unavailable") }
        } }.awaitAll()
    }

    private suspend fun deezer(query: String, linked: Boolean): List<Track> = withContext(Dispatchers.IO) {
        val endpoint = if (linked) {
            val path = URI(query).path
            val id = Regex("/(?:[a-z]{2}/)?track/([0-9]+)/?").matchEntire(path)?.groupValues?.get(1)
                ?: return@withContext emptyList()
            "https://api.deezer.com/track/$id".toHttpUrl()
        } else "https://api.deezer.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query).addQueryParameter("limit", "5").build()
        val tracks = client.newCall(Request.Builder().url(endpoint).header("Accept", "application/json").build()).execute().use { response ->
            check(response.isSuccessful)
            val text = response.body?.byteStream()?.use { it.readBytesBounded(2 * 1024 * 1024) }?.toString(Charsets.UTF_8) ?: error("body")
            parseDeezer(JSONObject(text), linked)
        }
        if (linked) tracks else coroutineScope {
            tracks.map { track -> async {
                if (track.previewUrl != null) track else enrichDeezerPreview(track)
            } }.awaitAll()
        }
    }

    /** The search endpoint may omit preview URLs; resolve only the same public track ID. */
    private fun enrichDeezerPreview(track: Track): Track = runCatching {
        val endpoint = "https://api.deezer.com/track/${track.id}".toHttpUrl()
        client.newCall(Request.Builder().url(endpoint).header("Accept", "application/json").build()).execute().use { response ->
            if (!response.isSuccessful) return@runCatching track
            val text = response.body?.byteStream()?.use { it.readBytesBounded(512 * 1024) }?.toString(Charsets.UTF_8)
                ?: return@runCatching track
            val detail = parseDeezer(JSONObject(text), single = true).singleOrNull()
            track.copy(previewUrl = detail?.previewUrl, previewAdvertised = detail?.previewAdvertised ?: track.previewAdvertised,
                previewHost = detail?.previewHost ?: track.previewHost,
                previewRejected = detail?.previewRejected ?: track.previewRejected)
        }
    }.getOrDefault(track)

    internal fun parseDeezer(root: JSONObject, single: Boolean = false): List<Track> {
        if (root.has("error")) error("Deezer refused search")
        val data = if (single) listOf(root) else root.optJSONArray("data")?.let { rows ->
            (0 until minOf(5, rows.length())).mapNotNull { rows.optJSONObject(it) }
        }.orEmpty()
        return data.mapNotNull { row ->
            val id = row.optString("id").takeIf { it.matches(Regex("[0-9]+")) } ?: return@mapNotNull null
            val title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val rawPreview = row.optString("preview").takeUnless { it.isBlank() || it == "null" }.orEmpty()
            val previewHost = runCatching { URI(rawPreview).host }.getOrNull()
                ?.takeIf { it.length <= 100 && it.matches(Regex("[A-Za-z0-9.-]+")) }
            val previewRejected = rawPreview.takeIf { it.isNotEmpty() }?.let(::deezerPreviewRejection)
            Track(Service.DEEZER, id, title, row.optJSONObject("artist")?.optString("name").orEmpty(),
                row.optJSONObject("album")?.let { it.optString("cover_xl").ifBlank { it.optString("cover_big") } }
                    ?.takeIf { it.startsWith("https://") }, "https://www.deezer.com/track/$id",
                rawPreview.takeIf(::isValidDeezerPreview), rawPreview.isNotEmpty(), previewHost, previewRejected)
        }.distinctBy { it.id }
    }

    internal fun isValidDeezerPreview(url: String): Boolean = deezerPreviewRejection(url) == null

    /** Return only a short allowlisted reason; never include the provider URL or its query. */
    internal fun deezerPreviewRejection(url: String): String? {
        if (url.isBlank()) return "missing"
        val uri = runCatching { URI(url) }.getOrNull() ?: return "malformed"
        return when {
            uri.scheme != "https" -> "scheme"
            uri.userInfo != null || uri.port != -1 -> "authority"
            uri.host?.lowercase() == "cdnt-preview.dzcdn.net" &&
                (!uri.path.startsWith("/") || uri.path.length > 2048 || uri.path.split('/').any { it == ".." }) -> "path"
            uri.host?.matches(Regex("cdns-preview-[a-z0-9-]+\\.dzcdn\\.net", RegexOption.IGNORE_CASE)) == true &&
                !uri.path.startsWith("/stream/") -> "path-prefix"
            uri.host?.matches(Regex("cdns-preview-[a-z0-9-]+\\.dzcdn\\.net", RegexOption.IGNORE_CASE)) == true &&
                !uri.path.endsWith(".mp3", true) -> "extension"
            uri.host?.lowercase() != "cdnt-preview.dzcdn.net" &&
                uri.host?.matches(Regex("cdns-preview-[a-z0-9-]+\\.dzcdn\\.net", RegexOption.IGNORE_CASE)) != true -> "host"
            else -> null
        }
    }

    /** Fetch only Deezer's advertised short preview, with strict host and size limits. */
    internal fun fetchDeezerPreview(track: Track): ByteArray {
        val url = track.previewUrl?.takeIf(::isValidDeezerPreview) ?: error("Deezer preview unavailable")
        client.newCall(Request.Builder().url(url).header("Accept", "audio/mpeg").build()).execute().use { response ->
            check(response.isSuccessful) { "Deezer preview unavailable" }
            val bytes = response.body?.byteStream()?.use { it.readBytesBounded(8 * 1024 * 1024) }
                ?: error("Deezer preview unavailable")
            check(bytes.size >= 4096) { "Deezer preview unavailable" }
            return bytes
        }
    }

    internal fun parseSoundCloud(root: JSONObject, limit: Int = 5): List<Track> {
        require(limit in 1..50) { "SoundCloud search result limit must be between 1 and 50" }
        val entries = root.optJSONArray("entries") ?: return emptyList()
        return (0 until minOf(limit, entries.length())).mapNotNull { i ->
            val row = entries.optJSONObject(i) ?: return@mapNotNull null
            val url = sequenceOf("webpage_url", "original_url", "url").mapNotNull { key ->
                ServiceLinks.parse(row.optString(key))?.takeIf { it.service == ServiceLinks.Service.SOUNDCLOUD }?.url
            }.firstOrNull() ?: return@mapNotNull null
            val id = row.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            Track(Service.SOUNDCLOUD, id, title,
                row.optString("artist").ifBlank { row.optString("uploader") }.take(240),
                row.optString("thumbnail").takeIf { it.startsWith("https://") }, url)
        }.distinctBy { it.url }
    }
}

private fun InputStream.readBytesBounded(maximum: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        require(out.size() + count <= maximum) { "Music metadata response exceeded size limit" }
        out.write(buffer, 0, count)
    }
}
