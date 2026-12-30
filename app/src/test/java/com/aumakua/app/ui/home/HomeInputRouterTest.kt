package com.aumakua.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeInputRouterTest {
    @Test fun supportedContentLinksOpenDirectlyInEitherMode() {
        val inputs = listOf(
            "https://www.youtube.com/watch?v=8vpN5ILAK0Q" to "https://www.youtube.com/watch?v=8vpN5ILAK0Q",
            "https://www.instagram.com/reel/ABC123/" to "https://www.instagram.com/reel/ABC123",
            "https://pin.it/35bsZ6sJQ" to "https://pin.it/35bsZ6sJQ",
        )
        for ((input, expected) in inputs) {
            assertEquals(HomeInputRouter.Action.OpenLink(expected), HomeInputRouter.route(input, musicMode = false))
            assertEquals(HomeInputRouter.Action.OpenLink(expected), HomeInputRouter.route(input, musicMode = true))
        }
    }

    @Test fun deezerAndSpotifyTrackLinksUseProviderResolverEvenWhenMusicModeIsOff() {
        val spotifyId = "4uLU6hMCjMI75M1A2tKUQC"
        assertEquals(com.aumakua.app.engine.MusicSearch.Service.SPOTIFY,
            com.aumakua.app.engine.MusicSearch.linkService("https://open.spotify.com/track/$spotifyId?si=share"))
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://www.deezer.com/track/123"),
            HomeInputRouter.route("https://www.deezer.com/track/123", musicMode = false),
        )
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://open.spotify.com/track/$spotifyId"),
            HomeInputRouter.route("https://open.spotify.com/track/$spotifyId?si=share", musicMode = false),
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


    @Test fun directSoundCloudAndYouTubeMusicLinksUseMusicMetadataRoute() {
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://soundcloud.com/artist/track"),
            HomeInputRouter.route("https://soundcloud.com/artist/track?utm_source=share", musicMode = false),
        )
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://soundcloud.com/artist/track"),
            HomeInputRouter.route("https://soundcloud.com/artist/track?utm_source=share", musicMode = true),
        )
        assertEquals(
            HomeInputRouter.Action.SearchMusic("https://music.youtube.com/watch?v=dQw4w9WgXcQ"),
            HomeInputRouter.route("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=share", musicMode = true),
        )
        assertEquals(
            com.aumakua.app.engine.MusicSearch.Service.YOUTUBE_MUSIC,
            com.aumakua.app.engine.MusicSearch.linkService("https://music.youtube.com/watch?v=dQw4w9WgXcQ"),
        )
    }

    @Test fun mixedTextAndRepeatedProviderLinksResolveOnceButConflictingLinksAreInvalid() {
        val id = "4uLU6hMCjMI75M1A2tKUQC"
        val link = "https://open.spotify.com/track/$id"
        assertEquals(
            HomeInputRouter.Action.SearchMusic(link),
            HomeInputRouter.route("Daft Punk - Get Lucky $link $link?si=share", musicMode = true),
        )
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("$link https://www.deezer.com/track/12345", musicMode = true))
    }

    @Test fun malformedProviderLinksNeverBecomeRawMusicQueries() {
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("https://www.deezer.com/track/not-a-number", musicMode = true))
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC", musicMode = true))
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("spotify:album:0123456789012345678901", musicMode = true))
        assertEquals(HomeInputRouter.Action.Invalid,
            HomeInputRouter.route("https://music.youtube.com/watch?list=playlist", musicMode = true))
    }

    @Test fun songNamesRemainPlainTextSearchAndProviderTextSearchKeepsBothSources() {
        assertEquals(HomeInputRouter.Action.SearchMusic("Artist — Song"),
            HomeInputRouter.route("  Artist — Song  ", musicMode = true))
    }


    @Test fun parserExtractsTrackIdsAndCollapsesTrackingAndHostVariants() {
        val deezer = MusicInputLinkParser.parseAll(
            "Daft Punk https://www.deezer.com/fr/track/123?utm_source=share https://deezer.com/track/123",
        )
        assertEquals(1, deezer.size)
        assertEquals("123", deezer.single().id)
        assertEquals(com.aumakua.app.engine.MusicSearch.Service.DEEZER, deezer.single().service)

        val soundcloud = MusicInputLinkParser.parseAll(
            "https://m.soundcloud.com/artist/track?utm_source=x https://soundcloud.com/artist/track",
        )
        assertEquals(1, soundcloud.size)
        assertEquals("artist/track", soundcloud.single().id)
        assertEquals("https://soundcloud.com/artist/track", soundcloud.single().url)

        val spotifyUri = MusicInputLinkParser.parse("spotify:track:4uLU6hMCjMI75M1A2tKUQC")
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", spotifyUri?.id)
    }

    @Test fun bareInstagramUsernameStillOpensProfileOutsideMusicMode() {
        assertEquals(HomeInputRouter.Action.OpenLink("https://www.instagram.com/apple/"),
            HomeInputRouter.route("@apple", musicMode = false))
        assertEquals(HomeInputRouter.Action.SearchMusic("@apple"),
            HomeInputRouter.route("@apple", musicMode = true))
    }
}
