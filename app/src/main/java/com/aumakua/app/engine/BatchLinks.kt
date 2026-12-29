package com.aumakua.app.engine

/** Extract URLs from prose/Markdown; prose is never mistaken for a profile identity. */
object BatchLinks {
    data class Input(val urls: List<String>, val invalid: List<String>, val duplicates: Int)
    private val starts = Regex("https?://", RegexOption.IGNORE_CASE)
    private val links = Regex("https?://[^\\s<>\"']*", RegexOption.IGNORE_CASE)
    fun separateLinks(text: String): String = starts.replace(text) { match ->
        if (match.range.first > 0 && text[match.range.first - 1] != '\n') "\n${match.value}" else match.value
    }

    /** Stable editor representation of exactly the supported, unique links. */
    fun numbered(urls: List<String>): String = urls.distinct().mapIndexed { index, url ->
        "${index + 1}. $url"
    }.joinToString("\n")

    fun parse(text: String): Input {
        val urls = linkedSetOf<String>(); val identities = mutableSetOf<String>()
        val invalid = mutableListOf<String>(); var duplicates = 0
        // Prose is not a link candidate. In particular, random text must not be
        // reported as an invalid URL or block valid links found elsewhere in the input.
        val candidates = links.findAll(separateLinks(text))
            .map { it.value.trimEnd(',', '.', ';', '،', ')', ']', '}') }
            .filter { it.isNotBlank() }
            .toList()
        for (input in candidates) {
            val uri = runCatching { java.net.URI(input) }.getOrNull()
            val authorityValid = !starts.containsMatchIn(input) || (uri != null && uri.userInfo == null && uri.port == -1)
            val url = if (authorityValid) LinkParser.inputUrl(input) else null
            if (url == null || LinkParser.parse(url) is LinkParser.Parsed.Invalid && ServiceLinks.parse(url) == null) {
                invalid.add(input)
            } else {
                // Distinct Instagram routes can resolve to the same canonical post ID.
                // The first valid URL remains the source used for scanning.
                val identity = when (val parsed = LinkParser.parse(url)) {
                    is LinkParser.Parsed.Post -> "instagram-post:${parsed.code}"
                    else -> ServiceLinks.parse(url)?.let { "${it.service}:${it.url}" } ?: url
                }
                if (!identities.add(identity)) duplicates++ else urls.add(url)
            }
        }
        return Input(urls.toList(), invalid, duplicates)
    }
}
