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
    enum class Service { DEEZER, SOUNDCLOUD, SPOTIFY, YOUTUBE_MUSIC }
    data class Track(val service: Service, val id: String, val title: String, val artist: String,
        val cover: String?, val url: String, val previewUrl: String? = null, val previewAdvertised: Boolean = previewUrl != null,
        val previewHost: String? = null, val previewRejected: String? = null,
        val metadataSources: Map<String, String> = emptyMap())
    data class Result(val service: Service, val tracks: List<Track>, val issue: String? = null)
    internal class MetadataIncompleteException : IllegalStateException()
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).callTimeout(25, TimeUnit.SECONDS).build()

    /** Return a source only for a syntactically valid direct track URL. */
    fun linkService(input: String): Service? = runCatching {
        val uri = URI(input.trim())
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return null
        if (uri.rawUserInfo != null || uri.port != -1) return null
        val path = uri.rawPath.orEmpty()
        when (uri.host?.lowercase(java.util.Locale.ROOT)) {
            "deezer.com", "www.deezer.com" ->
                if (Regex("/(?:[a-z]{2}/)?track/[0-9]{1,20}/?", RegexOption.IGNORE_CASE).matches(path)) Service.DEEZER else null
            "open.spotify.com" ->
                if (Regex("/(?:intl-[a-z]{2}(?:-[a-z]{2})?/)?track/[A-Za-z0-9]{22}/?", RegexOption.IGNORE_CASE).matches(path)) Service.SPOTIFY else null
            "soundcloud.com", "www.soundcloud.com", "m.soundcloud.com" -> {
                val link = ServiceLinks.parse(input)?.takeIf { it.service == ServiceLinks.Service.SOUNDCLOUD }
                if (link != null && URI(link.url).path.orEmpty().trim('/').split('/').size == 2) Service.SOUNDCLOUD else null
            }
            "music.youtube.com" -> {
                val ids = if (path.trimEnd('/') == "/watch") uri.rawQuery.orEmpty().split('&')
                    .filter { it.startsWith("v=") }.map { it.substringAfter('=') }.distinct() else emptyList()
                if (ids.size == 1 && ids.single().matches(Regex("[A-Za-z0-9_-]{11}"))) Service.YOUTUBE_MUSIC else null
            }
            else -> null
        }
    }.getOrNull()

    suspend fun search(context: Context, input: String): List<Result> {
        val query = input.trim().take(300)
        require(query.isNotBlank())
        return when (val linked = linkService(query)) {
            null -> aggregate(query, sourceOrder(null)) { service, term -> searchProvider(context, service, term) }
            Service.DEEZER -> aggregate(query, listOf(Service.DEEZER)) { _, _ -> deezer(context, query, linked = true) }
            Service.SOUNDCLOUD -> aggregate(query, listOf(Service.SOUNDCLOUD)) { _, _ ->
                ExternalEngine.searchSoundCloud(context, query)
            }
            Service.SPOTIFY -> listOf(Result(Service.SPOTIFY, emptyList(), "spotify-authorization-required"))
            Service.YOUTUBE_MUSIC -> {
                val resolvedResult = try {
                    Result(Service.YOUTUBE_MUSIC, youtubeMusic(query))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: MetadataIncompleteException) {
                    Result(Service.YOUTUBE_MUSIC, emptyList(), "music-metadata-incomplete")
                } catch (_: Exception) {
                    Result(Service.YOUTUBE_MUSIC, emptyList(), "youtube-music-metadata-unavailable")
                }
                val resolved = resolvedResult.tracks.singleOrNull()
                if (resolved == null) {
                    listOf(resolvedResult)
                } else {
                    // Resolve the source link first, then independently search both catalog providers
                    // with the returned title/creator. Never send the original URL as a search term.
                    aggregateResolved(resolved) { service, searchTerm ->
                        searchProvider(context, service, searchTerm)
                    }
                }
            }
        }
    }

    internal fun sourceOrder(linked: Service?): List<Service> =
        linked?.let { listOf(it) } ?: listOf(Service.DEEZER, Service.SOUNDCLOUD)

    internal fun metadataQuery(track: Track): String = listOf(track.title.trim().take(200), track.artist.trim().take(100))
        .filter { it.isNotBlank() }.joinToString(" ").take(300)

    internal suspend fun aggregateResolved(
        track: Track,
        searcher: suspend (Service, String) -> List<Track>,
    ): List<Result> {
        if (track.title.isBlank() || track.artist.isBlank())
            return listOf(Result(track.service, emptyList(), "music-metadata-incomplete"))
        val catalog = aggregate(metadataQuery(track), sourceOrder(null), searcher)
        return catalog + Result(track.service, listOf(track))
    }

    internal suspend fun aggregate(
        query: String,
        sources: List<Service>,
        searcher: suspend (Service, String) -> List<Track>,
    ): List<Result> = supervisorScope {
        sources.map { service -> async {
            try {
                Result(service, searcher(service, query))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Result(service, emptyList(), "music-provider-unavailable")
            }
        } }.awaitAll()
    }

    private suspend fun searchProvider(context: Context, service: Service, query: String): List<Track> = when (service) {
        Service.DEEZER -> deezer(context, query, linked = false)
        Service.SOUNDCLOUD -> ExternalEngine.searchSoundCloud(context, query)
        Service.SPOTIFY -> throw IllegalArgumentException("Spotify metadata requires authorization")
        Service.YOUTUBE_MUSIC -> throw IllegalArgumentException("YouTube Music accepts links, not catalog text search")
    }

    private suspend fun deezer(context: Context, query: String, linked: Boolean): List<Track> = withContext(Dispatchers.IO) {
        val payload = if (linked) {
            val trackId = Regex("/(?:[a-z]{2}/)?track/([0-9]{1,20})/?", RegexOption.IGNORE_CASE)
                .matchEntire(URI(query).rawPath.orEmpty())?.groupValues?.get(1)
                ?: return@withContext emptyList()
            ExternalEngine.resolveDeezerMetadata(context, trackId)
        } else {
            ExternalEngine.searchDeezerMetadata(context, query)
        }
        check(payload.optString("source") == "deezer") { "Unexpected Deezer adapter response" }
        val results = payload.optJSONArray("results") ?: org.json.JSONArray()
        parseDeezer(JSONObject().put("data", results))
    }

    private suspend fun youtubeMusic(query: String): List<Track> = withContext(Dispatchers.IO) {
        val uri = URI(query)
        val videoIds = uri.rawQuery.orEmpty().split('&').filter { it.startsWith("v=") }
            .map { it.substringAfter('=') }.distinct()
        val videoId = videoIds.singleOrNull()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?: return@withContext emptyList()
        val endpoint = "https://www.youtube.com/oembed".toHttpUrl().newBuilder()
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$videoId")
            .addQueryParameter("format", "json").build()
        val responseText = client.newCall(Request.Builder().url(endpoint).header("Accept", "application/json").build())
            .execute().use { response ->
                check(response.isSuccessful)
                response.body?.byteStream()?.use { it.readBytesBounded(512 * 1024) }?.toString(Charsets.UTF_8) ?: error("body")
            }
        listOf(parseYouTubeMusicOEmbed(videoId, JSONObject(responseText)))
    }

    /** Parse only metadata returned for the exact YouTube video ID; never expose media URLs. */
    internal fun parseYouTubeMusicOEmbed(id: String, root: JSONObject): Track {
        require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
        if (root.optString("type") != "video") throw MetadataIncompleteException()
        val title = root.optString("title").takeIf { it.isNotBlank() && it != "null" }
            ?: throw MetadataIncompleteException()
        val artist = root.optString("author_name").takeIf { it.isNotBlank() && it != "null" }
            ?: throw MetadataIncompleteException()
        val thumbnail = root.optString("thumbnail_url").takeIf { raw ->
            runCatching { URI(raw) }.getOrNull()?.let {
                it.scheme == "https" && it.host?.lowercase(java.util.Locale.ROOT) == "i.ytimg.com"
            } == true
        }
        return Track(Service.YOUTUBE_MUSIC, id, title.take(500), artist.take(300), thumbnail,
            "https://music.youtube.com/watch?v=$id", metadataSources = mapOf(
                "title" to "youtube.com/oembed.title",
                "artist" to "youtube.com/oembed.author_name",
                "cover" to if (thumbnail != null) "youtube.com/oembed.thumbnail_url" else "unavailable:youtube.com/oembed.thumbnail_url-empty-or-untrusted"))
    }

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
            val normalizedArtist = row.opt("artist") as? String
            val artist = normalizedArtist?.takeIf { it.isNotBlank() && it != "null" }
                ?: row.optJSONObject("artist")?.optString("name").orEmpty()
            val album = row.optJSONObject("album")
            val coverCandidates = listOf(row.optString("cover")) + listOfNotNull(album?.optString("cover_xl"),
                album?.optString("cover_big"), album?.optString("cover_medium"), album?.optString("cover"))
            val cover = coverCandidates.firstOrNull { value -> runCatching { URI(value) }.getOrNull()?.let { uri ->
                uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
                    uri.host?.lowercase(java.util.Locale.ROOT) in setOf("e-cdns-images.dzcdn.net", "cdns-images.dzcdn.net", "cdn-images.dzcdn.net")
            } == true }
            val sourceObject = row.optJSONObject("metadata_sources")
            val sources = listOf("title", "artist", "cover").associateWith { field ->
                sourceObject?.optString(field)?.takeIf { it.isNotBlank() }
                    ?: if (field == "artist" && artist.isBlank()) "unavailable:deezer.artist.name-empty"
                    else if (field == "cover" && cover == null) "unavailable:deezer.album-cover-empty"
                    else "deezer.search.$field"
            }
            Track(Service.DEEZER, id, title, artist, cover, "https://www.deezer.com/track/$id",
                rawPreview.takeIf(::isValidDeezerPreview), rawPreview.isNotEmpty(), previewHost, previewRejected, sources)
        }.distinctBy { it.id }
    }

    /** Fetch only Deezer's advertised short preview; never resolve a full-track URL. */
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

    internal fun parseSoundCloud(root: JSONObject, limit: Int = 5, sourcePrefix: String = "yt-dlp.extractor"): List<Track> {
        require(limit in 1..50) { "SoundCloud search result limit must be between 1 and 50" }
        val entries = root.optJSONArray("entries") ?: return emptyList()
        return (0 until minOf(limit, entries.length())).mapNotNull { i ->
            val row = entries.optJSONObject(i) ?: return@mapNotNull null
            val url = sequenceOf("webpage_url", "original_url", "url").mapNotNull { key ->
                ServiceLinks.parse(row.optString(key))?.takeIf { it.service == ServiceLinks.Service.SOUNDCLOUD }?.url
            }.firstOrNull() ?: return@mapNotNull null
            val id = row.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val directArtist = row.optString("artist").takeIf { it.isNotBlank() && it != "null" }
            val uploader = row.optString("uploader").takeIf { it.isNotBlank() && it != "null" }
            val artist = (directArtist ?: uploader).orEmpty().take(240)
            val thumbnailCandidates = buildList {
                row.optString("thumbnail").takeIf { it.isNotBlank() && it != "null" }?.let { add(it to "thumbnail") }
                row.optJSONArray("thumbnails")?.let { thumbnails ->
                    for (index in 0 until thumbnails.length()) {
                        thumbnails.optJSONObject(index)?.optString("url")
                            ?.takeIf { it.isNotBlank() && it != "null" }?.let { add(it to "thumbnails") }
                    }
                }
            }
            val safeThumbnail = thumbnailCandidates.firstOrNull { (raw, _) -> runCatching { URI(raw) }.getOrNull()?.let { uri ->
                val host = uri.host?.lowercase(java.util.Locale.ROOT).orEmpty()
                uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
                    (host.endsWith(".soundcloud.com") || host == "sndcdn.com" || host.endsWith(".sndcdn.com") ||
                        host == "scdn.co" || host.endsWith(".scdn.co"))
            } == true }
            val thumbnail = safeThumbnail?.first
            val thumbnailSource = safeThumbnail?.second ?: "thumbnail"
            val metadataSources = mapOf(
                "title" to "$sourcePrefix.title",
                "artist" to when {
                    directArtist != null -> "$sourcePrefix.artist"
                    uploader != null -> "$sourcePrefix.uploader"
                    else -> "unavailable:$sourcePrefix.artist-and-uploader-empty"
                },
                "cover" to if (thumbnail != null) "$sourcePrefix.$thumbnailSource"
                    else "unavailable:$sourcePrefix.thumbnail-empty")
            Track(Service.SOUNDCLOUD, id, title, artist, thumbnail, url, metadataSources = metadataSources)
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
