package com.aumakua.app.engine

import java.text.Normalizer
import java.util.Locale

/** Search normalization is NEVER used to rewrite the exact Go/profile identity. */
object AccountSearch {
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .replace('ي', 'ی').replace('ك', 'ک').replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "")
        .trim().removePrefix("@").lowercase(Locale.ROOT).replace(Regex("[._\\-\\s]+"), " ").trim().take(100)
    fun rank(users: List<InstagramDiscovery.User>): List<InstagramDiscovery.User> = users.distinctBy { it.id }
        .sortedWith(compareByDescending<InstagramDiscovery.User> { it.followers ?: -1L }.thenBy { it.username }).take(15)
}
