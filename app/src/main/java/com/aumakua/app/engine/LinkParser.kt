package com.aumakua.app.engine

/**
 * Parses and normalizes Instagram links. Accepts full URLs, URLs pasted with
 * surrounding text, and instagram.com / www.instagram.com / instagr.am hosts.
 */
object LinkParser {

    sealed class Parsed {
        data class Post(val code: String, val kind: Kind, val initialItem: Int? = null) : Parsed() {
            enum class Kind { P, REEL, TV }
        }

        data class Story(val username: String, val mediaId: String?, val providerKey: String? = null) : Parsed()
        data class Highlight(val highlightId: String, val username: String?, val mediaId: String? = null, val ownerId: String? = null) : Parsed()
        data class Profile(val username: String) : Parsed()
        data class Share(val token: String) : Parsed()
        data object Invalid : Parsed()
    }

    private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    private val USERNAME_BARE_REGEX = Regex("""^@?([A-Za-z0-9_.]{1,30})$""")
    private val hosts = setOf("instagram.com", "www.instagram.com", "instagr.am", "www.instagr.am")
    private val reserved = setOf("p", "reel", "reels", "tv", "stories", "s", "share", "explore", "direct", "about", "accounts", "graphql", "api")

    /** Keep only semantic selection parameters; never discard them with tracking data. */
    fun extractUrl(text: String): String? {
        ServiceLinks.parse(text)?.let { return it.url }
        val candidate = URL_REGEX.find(text)?.value?.trimEnd(',', '.', ';', ')', ']') ?: return null
        val uri = runCatching { java.net.URI(candidate) }.getOrNull() ?: return null
        if (uri.host?.lowercase() !in hosts || uri.userInfo != null || uri.port != -1) return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val query = query(uri)
        val semantic = buildList {
            query["img_index"]?.toIntOrNull()?.takeIf { it > 0 }?.let { add("img_index=$it") }
            query["story_media_id"]?.takeIf { it.matches(Regex("[0-9]{1,24}(?:_[0-9]{1,24})?")) }
                ?.let { add("story_media_id=$it") }
        }.joinToString("&")
        val localSelection = uri.rawFragment?.takeIf { it.matches(Regex("aumakua_public_story=[a-f0-9]{64}")) }
            ?.takeIf { path.matches(Regex("/stories/[A-Za-z0-9_.]{1,30}")) }
        return "https://www.instagram.com$path" + (if (semantic.isEmpty()) "" else "?$semantic") +
            (localSelection?.let { "#$it" } ?: "")
    }

    private fun query(uri: java.net.URI): Map<String, String> = uri.rawQuery.orEmpty().split('&').mapNotNull {
        if ('=' !in it) null else runCatching {
            java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }.getOrNull()
    }.toMap()

    fun parse(input: String): Parsed {
        if (ServiceLinks.parse(input) != null) return Parsed.Invalid
        val uri = extractUrl(input)?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return Parsed.Invalid
        val parts = uri.path.trim('/').split('/')
        val query = query(uri)
        val media = query["story_media_id"]?.split('_')
        val numeric = Regex("[0-9]{1,24}")
        fun highlight(id: String): Parsed = if (numeric.matches(id))
            Parsed.Highlight(id, null, media?.firstOrNull(), media?.getOrNull(1)) else Parsed.Invalid
        return when {
            parts.size == 2 && parts[0] == "s" -> {
                val token = parts[1]
                if (token.length !in 1..512 || !token.matches(Regex("[A-Za-z0-9_-]+={0,2}"))) return Parsed.Invalid
                val decoded = runCatching { String(java.util.Base64.getUrlDecoder().decode(token), Charsets.UTF_8) }.getOrNull()
                    ?: return Parsed.Invalid
                if (!decoded.startsWith("highlight:")) Parsed.Invalid else highlight(decoded.removePrefix("highlight:"))
            }
            parts.size == 3 && parts[0] == "stories" && parts[1] == "highlights" -> highlight(parts[2])
            parts.size == 2 && parts[0] == "stories" && looksLikeUsername(parts[1]) != null && parts[1] != "highlights" ->
                Parsed.Story(parts[1], null, uri.rawFragment?.removePrefix("aumakua_public_story="))
            parts.size == 3 && parts[0] == "stories" && looksLikeUsername(parts[1]) != null && numeric.matches(parts[2]) ->
                Parsed.Story(parts[1], parts[2])
            parts.size == 2 && parts[0].lowercase() in setOf("p", "reel", "reels", "tv") && parts[1].matches(Regex("[A-Za-z0-9_-]+")) -> {
                val kind = when (parts[0].lowercase()) {
                    "reel", "reels" -> Parsed.Post.Kind.REEL
                    "tv" -> Parsed.Post.Kind.TV
                    else -> Parsed.Post.Kind.P
                }
                Parsed.Post(parts[1], kind, query["img_index"]?.toIntOrNull()?.takeIf { it > 0 })
            }
            parts.size == 2 && parts[0] == "share" && parts[1].matches(Regex("[A-Za-z0-9_-]+")) -> Parsed.Share(parts[1])
            parts.size == 1 && looksLikeUsername(parts[0]) != null && parts[0].lowercase() !in reserved -> Parsed.Profile(parts[0])
            else -> Parsed.Invalid
        }
    }

    fun sameMediaId(left: String?, right: String?): Boolean {
        if (left == null || right == null) return false
        val pattern = Regex("[0-9]{1,24}(?:_[0-9]{1,24})?")
        return pattern.matches(left) && pattern.matches(right) && left.substringBefore('_') == right.substringBefore('_')
    }

    /** Initial visible item only; never a download-selection filter. */
    fun initialItem(input: String, items: List<MediaItem>): Int? = when (val parsed = parse(input)) {
        is Parsed.Post -> parsed.initialItem?.takeIf { requested -> items.any { it.index == requested } }
        is Parsed.Highlight -> parsed.mediaId?.let { id -> items.firstOrNull { it.mediaId?.substringBefore('_') == id }?.index }
        else -> null
    }

    fun looksLikeUsername(text: String): String? =
        USERNAME_BARE_REGEX.matchEntire(text.trim())?.groupValues?.get(1)

    fun profileUsername(input: String): String? =
        (parse(input) as? Parsed.Profile)?.username ?: looksLikeUsername(input)

    fun inputUrl(input: String): String? = extractUrl(input)
        ?: looksLikeUsername(input)?.let { "https://www.instagram.com/$it/" }

    /** Canonical permalink for a post code. */
    fun permalink(code: String, kind: Parsed.Post.Kind): String = when (kind) {
        Parsed.Post.Kind.P -> "https://www.instagram.com/p/$code/"
        Parsed.Post.Kind.REEL -> "https://www.instagram.com/reel/$code/"
        Parsed.Post.Kind.TV -> "https://www.instagram.com/tv/$code/"
    }

    /** Path used for the public embed endpoint. */
    fun embedPath(code: String, kind: Parsed.Post.Kind): String = when (kind) {
        Parsed.Post.Kind.P -> "/p/$code/embed/captioned/"
        Parsed.Post.Kind.REEL -> "/reel/$code/embed/captioned/"
        Parsed.Post.Kind.TV -> "/tv/$code/embed/captioned/"
    }

    /** Extracts a media id from a post code (shortcode → decimal id). */
    fun mediaIdFromShortcode(code: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        var id = 0L
        for (ch in code) {
            val idx = alphabet.indexOf(ch)
            require(idx >= 0) { "invalid shortcode char" }
            id = id * 64 + idx
        }
        return id.toString()
    }

    /** Extracts the shortcode from a media id (decimal → base64 shortcode). */
    fun shortcodeFromMediaId(id: String): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        var n = id.toLong()
        if (n == 0L) return "0"
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n % 64).toInt()
            sb.append(alphabet[rem])
            n /= 64
        }
        return sb.reverse().toString()
    }
}
