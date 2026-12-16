package com.aumakua.app.engine

/** Extract URLs from prose/Markdown; prose is never mistaken for a profile identity. */
object BatchLinks {
    data class Input(val urls: List<String>, val invalid: List<String>, val duplicates: Int)
    private val starts = Regex("https?://", RegexOption.IGNORE_CASE)
    private val links = Regex("https?://[^\\s<>\"']*", RegexOption.IGNORE_CASE)
    fun separateLinks(text: String): String = starts.replace(text) { match ->
        if (match.range.first > 0 && text[match.range.first - 1] != '\n') "\n${match.value}" else match.value
    }
    fun parse(text: String): Input {
        val urls = linkedSetOf<String>(); val invalid = mutableListOf<String>(); var duplicates = 0
        val candidates = links.findAll(separateLinks(text)).map { it.value.trimEnd(',', '.', ';', '،', ')', ']', '}') }.toList()
        for (input in candidates.ifEmpty { listOf(text.trim()).filter { it.isNotEmpty() } }) {
            val uri = runCatching { java.net.URI(input) }.getOrNull()
            val authorityValid = !starts.containsMatchIn(input) || (uri != null && uri.userInfo == null && uri.port == -1)
            val url = if (authorityValid) LinkParser.inputUrl(input) else null
            if (url == null || LinkParser.parse(url) is LinkParser.Parsed.Invalid && ServiceLinks.parse(url) == null) invalid.add(input)
            else if (!urls.add(url)) duplicates++
        }
        return Input(urls.toList(), invalid, duplicates)
    }
}
