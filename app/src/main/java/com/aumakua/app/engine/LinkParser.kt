package com.aumakua.app.engine

/**
 * Parses and normalizes Instagram links. Accepts full URLs, URLs pasted with
 * surrounding text, and instagram.com / www.instagram.com / instagr.am hosts.
 */
object LinkParser {

    sealed class Parsed {
        data class Post(val code: String, val kind: Kind) : Parsed() {
            enum class Kind { P, REEL, TV }
        }

        data class Story(val username: String, val mediaId: String?) : Parsed()
        data class Highlight(val highlightId: String, val username: String?) : Parsed()
        data class Profile(val username: String) : Parsed()
        data class Share(val token: String) : Parsed()
        data object Invalid : Parsed()
    }

    private val URL_REGEX = Regex(
        """https?://(?:www\.)?(?:instagram\.com|instagr\.am)/[^\s<>"']+""",
        RegexOption.IGNORE_CASE,
    )

    private val POST_REGEX = Regex(
        """instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val STORY_REGEX = Regex(
        """instagram\.com/stories/([A-Za-z0-9_.]+)/(\d+)""",
        RegexOption.IGNORE_CASE,
    )
    private val HIGHLIGHT_REGEX = Regex(
        """instagram\.com/stories/highlights/(\d+)""",
        RegexOption.IGNORE_CASE,
    )
    private val PROFILE_REGEX = Regex(
        """instagram\.com/([A-Za-z0-9_.]+)/?(?:\?.*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val SHARE_REGEX = Regex(
        """instagram\.com/share/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE,
    )
    private val USERNAME_BARE_REGEX = Regex("""^@?([A-Za-z0-9_.]{1,30})$""")

    /** Extracts the first Instagram URL from arbitrary pasted text. */
    fun extractUrl(text: String): String? =
        ServiceLinks.parse(text)?.url ?: URL_REGEX.find(text)?.value?.trim()?.trimEnd(',', '.', ';', ')')
            ?.substringBefore('?')?.substringBefore('#')?.trimEnd('/')
            ?.replaceFirst(Regex("https?://(?:www\\.)?(?:instagram\\.com|instagr\\.am)/", RegexOption.IGNORE_CASE),
                "https://www.instagram.com/")

    fun parse(input: String): Parsed {
        if (ServiceLinks.parse(input) != null) return Parsed.Invalid // separate provider dispatch
        val url = extractUrl(input) ?: run {
            // Bare username is handled by the caller (username browse flow).
            return Parsed.Invalid
        }
        // Order matters: highlights before stories (both live under /stories/).
        HIGHLIGHT_REGEX.find(url)?.let { m ->
            return Parsed.Highlight(m.groupValues[1], null)
        }
        STORY_REGEX.find(url)?.let { m ->
            return Parsed.Story(m.groupValues[1], m.groupValues[2])
        }
        POST_REGEX.find(url)?.let { m ->
            val code = m.groupValues[1]
            val kind = when (m.groupValues[0].substringAfter("instagram.com/").substringBefore('/').lowercase()) {
                "reel", "reels" -> Parsed.Post.Kind.REEL
                "tv" -> Parsed.Post.Kind.TV
                else -> Parsed.Post.Kind.P
            }
            return Parsed.Post(code, kind)
        }
        SHARE_REGEX.find(url)?.let { m ->
            return Parsed.Share(m.groupValues[1])
        }
        PROFILE_REGEX.find(url)?.let { m ->
            val username = m.groupValues[1].substringBefore('?')
            if (username.isNotBlank() &&
                username.lowercase() !in setOf("p", "reel", "reels", "tv", "stories", "share", "explore", "direct", "about")
            ) {
                return Parsed.Profile(username)
            }
        }
        return Parsed.Invalid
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
