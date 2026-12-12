package com.aumakua.app.engine

/** No silent truncation/count cap. Token boundaries include adjacent HTTP(S) starts. */
object BatchLinks {
    data class Input(val urls: List<String>, val invalid: List<String>, val duplicates: Int)
    private val starts = Regex("https?://", RegexOption.IGNORE_CASE)

    /** Idempotent editor normalization. Never edits URL contents, query encoding or case. */
    fun separateLinks(text: String): String = starts.replace(text) { match ->
        if (match.range.first > 0 && text[match.range.first - 1] != '\n') "\n${match.value}" else match.value
    }

    fun parse(text: String): Input {
        val urls = linkedSetOf<String>()
        val invalid = mutableListOf<String>()
        var duplicates = 0
        for (token in separateLinks(text).split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val input = token.trim().trim(',', ';', '،', '(', ')', '<', '>')
            // Validate the actual authority before any substring extraction; reject wrapped
            // foreign URLs, credentials and nonstandard ports rather than finding a URL inside.
            val uri = runCatching { java.net.URI(input) }.getOrNull()
            val isUrl = starts.containsMatchIn(input)
            val authorityValid = !isUrl || (uri != null && uri.userInfo == null && uri.port == -1 &&
                uri.host?.lowercase() in (setOf("instagram.com", "www.instagram.com", "instagr.am", "www.instagr.am") + ServiceLinks.hosts.values.flatten()))
            val url = if (authorityValid) LinkParser.inputUrl(input) else null
            if (url == null || LinkParser.parse(url) is LinkParser.Parsed.Invalid && ServiceLinks.parse(url) == null) invalid.add(input)
            else if (!urls.add(url)) duplicates++
        }
        return Input(urls.toList(), invalid, duplicates)
    }
}
