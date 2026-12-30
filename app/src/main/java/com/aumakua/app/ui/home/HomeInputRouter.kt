package com.aumakua.app.ui.home

import com.aumakua.app.engine.LinkParser

/** A recognized provider link follows its provider route; only plain text uses the music toggle. */
internal object HomeInputRouter {
    sealed interface Action {
        data class OpenLink(val url: String) : Action
        data class SearchMusic(val query: String) : Action
        data object Invalid : Action
    }

    private val urlLike = Regex("(?i)(?:[a-z][a-z0-9+.-]*://|www\\.|spotify:)")

    fun route(input: String, musicMode: Boolean): Action {
        val text = input.trim()
        if (text.isEmpty()) return Action.Invalid

        // Track links embedded in a title/prefix are routed to their own metadata
        // resolver before generic media links (notably SoundCloud and YouTube).
        val musicLinks = MusicInputLinkParser.parseAll(text)
        if (musicLinks.isNotEmpty()) {
            if (musicLinks.size != 1) return Action.Invalid
            return Action.SearchMusic(musicLinks.single().url)
        }

        // Preserve direct routes for supported non-music media links.
        LinkParser.extractUrl(text)?.let { return Action.OpenLink(it) }

        // Never pass malformed, unsupported, or ambiguous URL-looking input to a provider search.
        if (urlLike.containsMatchIn(text)) return Action.Invalid

        if (musicMode) return Action.SearchMusic(text)
        return LinkParser.inputUrl(text)?.let { Action.OpenLink(it) } ?: Action.Invalid
    }
}
