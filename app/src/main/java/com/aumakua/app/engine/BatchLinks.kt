package com.aumakua.app.engine

/** No silent truncation or count cap. Work is persisted and executed serially, not 200 HTTP calls at once. */
object BatchLinks {
    data class Input(val urls: List<String>, val invalid: List<String>, val duplicates: Int)
    fun parse(text: String): Input {
        val urls = linkedSetOf<String>()
        val invalid = mutableListOf<String>()
        var duplicates = 0
        for (token in text.split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val input = token.trim().trim(',', ';', '،', '(', ')', '<', '>')
            val url = LinkParser.inputUrl(input)
            if (url == null || LinkParser.parse(url) is LinkParser.Parsed.Invalid) invalid.add(input)
            else if (!urls.add(url)) duplicates++
        }
        return Input(urls.toList(), invalid, duplicates)
    }
}
