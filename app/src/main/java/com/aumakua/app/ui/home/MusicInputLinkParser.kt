package com.aumakua.app.ui.home

import com.aumakua.app.engine.MusicSearch
import com.aumakua.app.engine.ServiceLinks
import java.net.URI
import java.util.Locale

/** Strict parser for one or more supported music-track links embedded in free-form input. */
internal object MusicInputLinkParser {
    data class Link(val service: MusicSearch.Service, val id: String, val url: String)

    private val urlToken = Regex(
        """(?i)(?:https?://|www\.)[^\s<>"'()]+|(?<![A-Za-z0-9.-])(?:open\.spotify\.com|(?:www\.)?deezer\.com|(?:www\.)?soundcloud\.com|music\.youtube\.com)/[^\s<>"'()]+""",
    )
    private val spotifyUriToken = Regex("(?i)spotify:track:[A-Za-z0-9]{22}")
    private val spotifyId = Regex("[A-Za-z0-9]{22}")
    private val deezerId = Regex("[0-9]{1,20}")
    private val youtubeId = Regex("[A-Za-z0-9_-]{11}")

    /** Parse music links from text, canonicalize them, and collapse repeated share URLs. */
    fun parseAll(input: String): List<Link> {
        val candidates = buildList {
            urlToken.findAll(input).forEach { match ->
                add(match.value.trimEnd(',', '.', ';', ')', ']', '}', '،'))
            }
            spotifyUriToken.findAll(input).forEach { add(it.value) }
        }
        return candidates.mapNotNull(::parseToken).distinctBy { "${it.service}:${it.url}" }
    }

    /** A single unambiguous track link; repeated copies of the same link still count as one. */
    fun parse(input: String): Link? = parseAll(input).singleOrNull()

    private fun parseToken(raw: String): Link? {
        if (raw.startsWith("spotify:", ignoreCase = true)) {
            val id = raw.substringAfterLast(':').takeIf(spotifyId::matches) ?: return null
            return Link(MusicSearch.Service.SPOTIFY, id, "https://open.spotify.com/track/$id")
        }
        val candidate = when {
            raw.startsWith("www.", ignoreCase = true) -> "https://$raw"
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> raw
            else -> "https://$raw"
        }
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return null
        if (uri.rawUserInfo != null || uri.port != -1) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val path = uri.rawPath.orEmpty()

        when (host) {
            "deezer.com", "www.deezer.com" -> {
                val id = Regex("/(?:[a-z]{2}/)?track/([0-9]{1,20})/?", RegexOption.IGNORE_CASE)
                    .matchEntire(path)?.groupValues?.get(1)?.takeIf(deezerId::matches) ?: return null
                return Link(MusicSearch.Service.DEEZER, id, "https://www.deezer.com/track/$id")
            }
            "open.spotify.com" -> {
                val id = Regex("/(?:intl-[a-z]{2}(?:-[a-z]{2})?/)?track/([A-Za-z0-9]{22})/?", RegexOption.IGNORE_CASE)
                    .matchEntire(path)?.groupValues?.get(1)?.takeIf(spotifyId::matches) ?: return null
                return Link(MusicSearch.Service.SPOTIFY, id, "https://open.spotify.com/track/$id")
            }
            "music.youtube.com" -> {
                if (path.trimEnd('/') != "/watch") return null
                val id = queryParameter(uri.rawQuery, "v")?.takeIf(youtubeId::matches) ?: return null
                return Link(MusicSearch.Service.YOUTUBE_MUSIC, id, "https://music.youtube.com/watch?v=$id")
            }
            "soundcloud.com", "www.soundcloud.com", "m.soundcloud.com" -> {
                val link = ServiceLinks.parse(candidate)?.takeIf { it.service == ServiceLinks.Service.SOUNDCLOUD } ?: return null
                val soundCloudUri = URI(link.url)
                val trackPath = soundCloudUri.path.orEmpty().trim('/')
                if (trackPath.split('/').size != 2) return null
                val accessToken = soundCloudUri.rawQuery.orEmpty().split('&')
                    .filter { it.substringBefore('=') == "secret_token" && '=' in it }
                    .distinct().joinToString("&")
                val canonical = "https://soundcloud.com/$trackPath" + if (accessToken.isEmpty()) "" else "?$accessToken"
                return Link(MusicSearch.Service.SOUNDCLOUD, trackPath, canonical)
            }
            else -> return null
        }
    }

    private fun queryParameter(rawQuery: String?, key: String): String? {
        val values = rawQuery.orEmpty().split('&').mapNotNull { item ->
            if (item.substringBefore('=') == key && '=' in item) item.substringAfter('=') else null
        }.distinct()
        return values.singleOrNull()
    }
}
