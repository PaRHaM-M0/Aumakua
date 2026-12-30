package com.aumakua.app.engine

import java.net.URI

/** Only explicit supported content pages enter the external extractor; no arbitrary URLs. */
object ServiceLinks {
    enum class Service { YOUTUBE, X, PINTEREST, TIKTOK, THREADS, SOUNDCLOUD }
    data class Link(val service: Service, val url: String)
    private val pattern = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
    val hosts = mapOf(
        Service.SOUNDCLOUD to setOf("soundcloud.com", "www.soundcloud.com", "m.soundcloud.com"),
        Service.YOUTUBE to setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be", "youtube-nocookie.com", "www.youtube-nocookie.com"),
        Service.X to setOf("x.com", "www.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com"),
        Service.PINTEREST to setOf("pinterest.com", "www.pinterest.com", "pin.it"),
        Service.TIKTOK to setOf("tiktok.com", "www.tiktok.com", "m.tiktok.com", "vm.tiktok.com", "vt.tiktok.com"),
        Service.THREADS to setOf("threads.net", "www.threads.net", "threads.com", "www.threads.com"),
    )
    private val pinterestDomains = setOf("com", "fr", "de", "ch", "jp", "cl", "ca", "it", "co.uk", "nz", "ru",
        "com.au", "at", "pt", "co.kr", "es", "com.mx", "dk", "ph", "th", "com.uy", "co", "nl", "info",
        "kr", "ie", "vn", "com.vn", "ec", "mx", "in", "pe", "co.at", "hu", "co.in", "co.nz", "id",
        "com.ec", "com.py", "tw", "be", "uk", "com.bo", "com.pe")
    private fun isPinterest(host: String) = pinterestDomains.any { host == "pinterest.$it" || host == "www.pinterest.$it" }

    fun parse(text: String): Link? {
        val raw = pattern.find(text)?.value?.trimEnd(',', '.', ';', ')', '،') ?: return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.userInfo != null || uri.port != -1) return null
        val host = uri.host?.lowercase() ?: return null
        val service = hosts.entries.firstOrNull { host in it.value }?.key
            ?: if (isPinterest(host)) Service.PINTEREST else return null
        val path = uri.path.orEmpty()
        val content = when (service) {
            Service.SOUNDCLOUD -> path.matches(Regex("/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+/?")) &&
                path.trim('/').substringBefore('/') !in setOf("discover", "search", "you", "settings", "stream") &&
                path.trim('/').substringAfter('/') !in setOf("sets", "tracks", "likes", "reposts", "albums", "popular-tracks")
            Service.YOUTUBE -> if (host == "youtu.be") path.matches(Regex("/[A-Za-z0-9_-]{11}/?"))
                else path.matches(Regex("/(shorts|live|embed|v)/[A-Za-z0-9_-]{11}/?")) ||
                    (path.trimEnd('/') == "/watch" && uri.rawQuery.orEmpty().split('&').any { it.matches(Regex("v=[A-Za-z0-9_-]{11}")) })
            Service.X -> path.matches(Regex("/(?:[^/]+/status|i/web/status|statuses)/[0-9]+(?:/(?:video|photo)/[0-9]+)?/?"))
            Service.PINTEREST -> host == "pin.it" && path.length > 1 || path.matches(Regex("/pin/(?:[A-Za-z0-9_-]+--)?[0-9]+(?:/sent)?/?")) ||
                (host != "pin.it" && pinterestBoardPath(path))
            Service.TIKTOK -> host in setOf("vm.tiktok.com", "vt.tiktok.com") && path.length > 1 ||
                path.matches(Regex("/(?:@[^/]+/(?:video|photo)/[0-9]+|t/[^/]+)/?"))
            Service.THREADS -> path.matches(Regex("/(?:@[^/]+/post|t)/[A-Za-z0-9_-]+/?"))
        }
        if (!content) return null
        // Keep only parameters that select content or grant explicit track access.
        // Share/analytics parameters never survive normalization or deduplication.
        val keep = when (service) {
            Service.YOUTUBE -> setOf("v")
            Service.SOUNDCLOUD -> setOf("secret_token")
            else -> emptySet()
        }
        val query = uri.rawQuery.orEmpty().split('&').filter { it.substringBefore('=') in keep }.joinToString("&")
        return Link(service, URI("https", null, host, -1, uri.path, null, null).toASCIIString() +
            if (query.isNotEmpty()) "?$query" else "")
    }
    private fun pinterestBoardPath(path: String): Boolean {
        val parts = path.trim('/').split('/')
        val reserved = setOf("pin", "search", "ideas", "today", "explore", "settings", "business", "login", "logout", "url_shortener", "resource", "topics", "categories", "_", "accounts")
        return parts.size == 2 && parts[0].lowercase() !in reserved &&
            parts.all { it.matches(Regex("[\\p{L}\\p{N}_-]+")) }
    }

    /** Stable provider identity for batch deduplication. Prefer the media ID over URL syntax,
     * but keep access-bearing SoundCloud tokens and unresolved short-link tokens distinct. */
    fun identity(link: Link): String {
        val uri = URI(link.url)
        val path = uri.path.orEmpty()
        return when (link.service) {
            Service.YOUTUBE -> "${link.service}:${extractionUrl(link).substringAfter("v=")}"
            Service.X -> Regex("/(?:[^/]+/status|i/web/status|statuses)/([0-9]+)(?:/.*)?/?")
                .find(path)?.groupValues?.get(1)?.let { "${link.service}:$it" } ?: "${link.service}:${uri.host}:${path}"
            Service.PINTEREST -> {
                val pinId = Regex("/pin/(?:[A-Za-z0-9_-]+--)?([0-9]+)(?:/sent)?/?")
                    .matchEntire(path)?.groupValues?.get(1)
                if (pinId != null) "${link.service}:pin:$pinId"
                else if (uri.host != "pin.it") "${link.service}:board:${path.trimEnd('/').lowercase(java.util.Locale.ROOT)}"
                else "${link.service}:${uri.host}:${path}"
            }
            Service.TIKTOK -> Regex("/@[^/]+/(?:video|photo)/([0-9]+)/?")
                .matchEntire(path)?.groupValues?.get(1)?.let { "${link.service}:$it" } ?: "${link.service}:${uri.host}:${path}"
            Service.THREADS -> Regex("/@[^/]+/post/([A-Za-z0-9_-]+)/?")
                .matchEntire(path)?.groupValues?.get(1)?.let { "${link.service}:$it" } ?: "${link.service}:${uri.host}:${path}"
            Service.SOUNDCLOUD -> "${link.service}:${link.url}"
        }
    }

    fun isPinterestBoard(link: Link): Boolean = link.service == Service.PINTEREST &&
        URI(link.url).host != "pin.it" && pinterestBoardPath(URI(link.url).path.orEmpty())

    /** Pinterest short links may traverse a same-provider shortener before the pin page.
     * This route is allowed ONLY during bounded redirect resolution, not as user content. */
    fun redirectUrl(service: Service, target: String): String? {
        parse(target)?.takeIf { it.service == service }?.let { return it.url }
        if (service != Service.PINTEREST) return null
        val uri = runCatching { URI(target) }.getOrNull() ?: return null
        val host = uri.host.orEmpty().lowercase()
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 ||
            (!isPinterest(host) && host != "api.pinterest.com")) return null
        if (!uri.path.orEmpty().matches(Regex("/url_shortener/[A-Za-z0-9_-]+/(?:redirect/?)?"))) return null
        return target
    }

    /** Remove share/tracking parameters, keeping the exact video ID. Never dereference arbitrary URLs. */
    fun extractionUrl(link: Link): String {
        if (link.service == Service.PINTEREST && URI(link.url).host != "pin.it") {
            val uri = URI(link.url)
            val host = if (uri.host == "pinterest.com") "www.pinterest.com" else uri.host
            return URI("https", null, host, -1, uri.path.trimEnd('/') + "/", null, null).toASCIIString()
        }
        if (link.service != Service.YOUTUBE) return link.url
        val uri = URI(link.url)
        val id = if (uri.host == "youtu.be" || uri.path != "/watch" && uri.path != "/watch/")
            uri.path.trimEnd('/').substringAfterLast('/')
        else uri.rawQuery.orEmpty().split('&').first { it.startsWith("v=") }.substringAfter("v=")
        require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
        return "https://www.youtube.com/watch?v=$id"
    }

}
