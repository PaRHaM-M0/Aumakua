package com.aumakua.app.engine

/** Conservative review suggestion, NOT a claim that arbitrary Info prose is lyrics. */
object LyricsCandidate {
    fun from(description: String): String? {
        val lines = description.lines().map { it.trim() }
        val blocks = mutableListOf<List<String>>()
        var block = mutableListOf<String>()
        fun flush() { if (block.isNotEmpty()) blocks.add(block.toList()); block = mutableListOf() }
        for (line in lines) {
            val excluded = line.isBlank() || line.contains(Regex("https?://|www\\.|@|©|℗", RegexOption.IGNORE_CASE)) ||
                line.matches(Regex("(?i)(behind the track|info|description|about)\\s*:?") ) ||
                line.contains(Regex("(?i)\\b(produced|mixed|mastered|artwork|released|written) by\\b|follow (me|us)|all rights reserved|available (on|now)|subscribe"))
            if (excluded) flush() else block.add(line)
        }
        flush()
        return blocks.filter { verse ->
            verse.size >= 6 && verse.sumOf { it.length } >= 120 && verse.all { it.length in 5..140 } &&
                verse.count { it.any(Char::isLetter) } == verse.size &&
                (verse.distinct().size < verse.size || verse.size >= 8)
        }.maxByOrNull { it.size }?.joinToString("\n")
    }

    /** A Python-compatible literal capture of the exact source block, never shell syntax. */
    fun metadataPattern(text: String): String {
        val escaped = buildString {
            for (c in text) when (c) {
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                in "\\.^$|?*+(){}[]" -> { append('\\'); append(c) }
                else -> append(c)
            }
        }
        return "(?s)(?:^|\\n)\\s*(?P<meta_lyrics>$escaped)\\s*(?:\\n|$)"
    }
}
