package com.aumakua.app.ui.home

import com.aumakua.app.engine.LinkParser
import com.aumakua.app.engine.MusicSearch

/** A recognized link always follows its content route; the music toggle only changes plain-text intent. */
internal object HomeInputRouter {
    sealed interface Action {
        data class OpenLink(val url: String) : Action
        data class SearchMusic(val query: String) : Action
        data object Invalid : Action
    }

    private val urlLike = Regex("(?i)(?:https?://|www\\.)")
    private val urlToken = Regex("""https?://[^\\s<>\"']+""", RegexOption.IGNORE_CASE)

    fun route(input: String, musicMode: Boolean): Action {
        val text = input.trim()
        if (text.isEmpty()) return Action.Invalid

        // Instagram and supported external media links are always opened directly,
        // even if the user left music search toggled on.
        LinkParser.extractUrl(text)?.let { return Action.OpenLink(it) }

        // Deezer/Spotify track URLs use their provider-specific resolver rather than
        // the generic media preview. They are links too, so they are never sent back
        // as raw artist/title search terms by accident.
        val providerLink = urlToken.find(text)?.value?.trimEnd(',', '.', ';', ')', ']', '}')
        if (providerLink != null && MusicSearch.linkService(providerLink) != null)
            return Action.SearchMusic(providerLink)

        // Don't turn a malformed or unsupported URL into a search for its whole URL.
        if (urlLike.containsMatchIn(text)) return Action.Invalid

        if (musicMode) return Action.SearchMusic(text)
        return LinkParser.inputUrl(text)?.let { Action.OpenLink(it) } ?: Action.Invalid
    }
}
