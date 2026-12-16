package com.aumakua.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeInputRouterTest {
    @Test fun supportedContentLinksOpenDirectlyInEitherMode() {
        val inputs = listOf(
            "https://www.youtube.com/watch?v=8vpN5ILAK0Q" to "https://www.youtube.com/watch?v=8vpN5ILAK0Q",
            "https://soundcloud.com/artist/track?utm_source=share" to "https://soundcloud.com/artist/track",
            "https://www.instagram.com/reel/ABC123/" to "https://www.instagram.com/reel/ABC123",
            "https://pin.it/35bsZ6sJQ" to "https://pin.it/35bsZ6sJQ",
        )
        for ((input, expected) in inputs) {
            assertEquals(HomeInputRouter.Action.OpenLink(expected), HomeInputRouter.route(input, musicMode = false))
            assertEquals(HomeInputRouter.Action.OpenLink(expected), HomeInputRouter.route(input, musicMode = true))
        }
    }

    @Test fun deezerAndSpotifyTrackLinksUseProviderResolverEvenWhenMusicModeIsOff() {
        assertEquals(com.aumakua.app.engine.MusicSearch.Service.SPOTIFY,
            com.aumakua.app.engine.MusicSearch.linkService("https://open.spotify.com/track/abc?si=share"))
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://www.deezer.com/track/123"),
            HomeInputRouter.route("https://www.deezer.com/track/123", musicMode = false),
        )
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://open.spotify.com/track/abc?si=share"),
            HomeInputRouter.route("https://open.spotify.com/track/abc?si=share", musicMode = false),
        )
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://www.deezer.com/track/123"),
            HomeInputRouter.route("track: https://www.deezer.com/track/123.", musicMode = true),
        )
    }

    @Test fun onlyPlainTextUsesTheMusicToggleAndBadUrlsAreNeverSearched() {
        assertEquals(HomeInputRouter.Action.SearchMusic("Daft Punk"),
            HomeInputRouter.route("  Daft Punk  ", musicMode = true))
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("Daft Punk", musicMode = false))
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("https://example.invalid/track", musicMode = true))
    }

    @Test fun bareInstagramUsernameStillOpensProfileOutsideMusicMode() {
        assertEquals(HomeInputRouter.Action.OpenLink("https://www.instagram.com/apple/"),
            HomeInputRouter.route("@apple", musicMode = false))
        assertEquals(HomeInputRouter.Action.SearchMusic("@apple"),
            HomeInputRouter.route("@apple", musicMode = true))
    }
}
