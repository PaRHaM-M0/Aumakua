package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicSearchTest {
    @Test fun `deezer metadata does not promote a preview URL to a download`() {
        val track = MusicSearch.parseDeezer(JSONObject("""{"data":[{"id":123,"title":"Track","artist":{"name":"Artist"},"preview":"https://preview.invalid/30sec.mp3","album":{"cover_xl":"https://art.invalid/cover.jpg"}}]}""")).single()
        assertEquals("https://www.deezer.com/track/123", track.url)
        assertEquals("Artist", track.artist)
        assertEquals("deezer.search.artist", track.metadataSources["artist"])
        assertEquals("unavailable:deezer.album-cover-empty", track.metadataSources["cover"])
        assertEquals("deezer.search.title", track.metadataSources["title"])
        assertEquals(MusicSearch.Service.DEEZER, track.service)
        assertNull("Untrusted host must not become a preview action", track.previewUrl)
        assertTrue("Do not erase the fact that the API advertised an unusable preview", track.previewAdvertised)
        assertEquals("preview.invalid", track.previewHost)
        assertEquals("host", track.previewRejected)
    }
    @Test fun `only Deezer preview CDN URLs are exposed for explicit preview playback`() {
        val root = JSONObject("""{"data":[{"id":124,"title":"Track","preview":"https://cdns-preview-7.dzcdn.net/stream/sample.mp3"}]}""")
        assertEquals("https://cdns-preview-7.dzcdn.net/stream/sample.mp3", MusicSearch.parseDeezer(root).single().previewUrl)
        assertTrue(MusicSearch.isValidDeezerPreview("https://cdnt-preview.dzcdn.net/stream/sample.mp3"))
        assertTrue(MusicSearch.isValidDeezerPreview("https://cdnt-preview.dzcdn.net/api/preview/sample"))
        assertFalse(MusicSearch.isValidDeezerPreview("https://cdns-preview-7.dzcdn.net.evil.invalid/stream/a.mp3"))
        assertFalse(MusicSearch.isValidDeezerPreview("http://cdns-preview-7.dzcdn.net/stream/a.mp3"))
    }
    @Test fun `music links reject credential and port spoofing`() {
        assertNull(MusicSearch.linkService("https://open.spotify.com@evil.invalid/track/x"))
        assertNull(MusicSearch.linkService("https://open.spotify.com:444/track/x"))
        assertEquals(MusicSearch.Service.SPOTIFY, MusicSearch.linkService("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=tracking"))
    }

    @Test fun `youtube music oembed resolves only title channel and a safe thumbnail`() {
        val id = "dQw4w9WgXcQ"
        val track = MusicSearch.parseYouTubeMusicOEmbed(id,
            JSONObject("""{"type":"video","title":"Song title","author_name":"Artist channel","thumbnail_url":"https://i.ytimg.com/vi/$id/hqdefault.jpg"}"""))
        assertEquals(MusicSearch.Service.YOUTUBE_MUSIC, track.service)
        assertEquals(id, track.id)
        assertEquals("Song title", track.title)
        assertEquals("Artist channel", track.artist)
        assertNull(track.previewUrl)
        assertTrue(track.url.startsWith("https://music.youtube.com/watch?v="))
        val untrustedThumbnail = MusicSearch.parseYouTubeMusicOEmbed(id,
            JSONObject("""{"type":"video","title":"Song title","author_name":"Artist channel","thumbnail_url":"https://evil.invalid/image.jpg"}"""))
        assertNull(untrustedThumbnail.cover)
        assertThrows(MusicSearch.MetadataIncompleteException::class.java) {
            MusicSearch.parseYouTubeMusicOEmbed(id, JSONObject("""{"type":"video","title":"No creator"}"""))
        }
    }

    @Test fun `music link classification requires track routes not just a provider hostname`() {
        assertNull(MusicSearch.linkService("https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC"))
        assertNull(MusicSearch.linkService("https://www.deezer.com/track/not-numeric"))
        assertNull(MusicSearch.linkService("https://music.youtube.com/watch?list=playlist"))
        assertEquals(MusicSearch.Service.DEEZER, MusicSearch.linkService("https://www.deezer.com/track/123"))
        assertEquals(MusicSearch.Service.SOUNDCLOUD, MusicSearch.linkService("https://soundcloud.com/artist/track"))
    }


    @Test fun `plain title searches Deezer first and keeps SoundCloud independent`() {
        assertEquals(listOf(MusicSearch.Service.DEEZER, MusicSearch.Service.SOUNDCLOUD),
            MusicSearch.sourceOrder(null))
        assertEquals(listOf(MusicSearch.Service.SOUNDCLOUD), MusicSearch.sourceOrder(MusicSearch.Service.SOUNDCLOUD))
    }


    @Test fun `provider failures stay attached to their source and do not replace other results`() = kotlinx.coroutines.runBlocking {
        val seen = mutableMapOf<MusicSearch.Service, String>()
        val results = MusicSearch.aggregate("Song Artist", MusicSearch.sourceOrder(null)) { service, query ->
            seen[service] = query
            if (service == MusicSearch.Service.DEEZER) throw java.io.IOException("offline")
            listOf(MusicSearch.Track(service, "sc-1", "Song", "Artist", null,
                "https://soundcloud.com/artist/song"))
        }
        assertEquals(listOf(MusicSearch.Service.DEEZER, MusicSearch.Service.SOUNDCLOUD), results.map { it.service })
        assertEquals("music-provider-unavailable", results[0].issue)
        assertTrue(results[0].tracks.isEmpty())
        assertNull(results[1].issue)
        assertEquals("sc-1", results[1].tracks.single().id)
        assertEquals("Song Artist", seen[MusicSearch.Service.DEEZER])
        assertEquals("Song Artist", seen[MusicSearch.Service.SOUNDCLOUD])
    }

    @Test fun `resolved YouTube title and artist feed both provider queries without auto selection`() = kotlinx.coroutines.runBlocking {
        val seed = MusicSearch.Track(MusicSearch.Service.YOUTUBE_MUSIC, "dQw4w9WgXcQ", "Echoes", "Artist Name",
            null, "https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        val seen = mutableMapOf<MusicSearch.Service, String>()
        val results = MusicSearch.aggregateResolved(seed) { service, query ->
            seen[service] = query
            listOf(MusicSearch.Track(service, "${service.name.lowercase()}-1", "Echoes (candidate)", "Artist Name",
                null, if (service == MusicSearch.Service.DEEZER) "https://www.deezer.com/track/123" else "https://soundcloud.com/artist/echoes"))
        }
        assertEquals("Echoes Artist Name", seen[MusicSearch.Service.DEEZER])
        assertEquals("Echoes Artist Name", seen[MusicSearch.Service.SOUNDCLOUD])
        assertEquals(listOf(MusicSearch.Service.DEEZER, MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.YOUTUBE_MUSIC),
            results.map { it.service })
        assertEquals(1, results[0].tracks.size)
        assertEquals(1, results[1].tracks.size)
        assertEquals("dQw4w9WgXcQ", results[2].tracks.single().id)
    }

    @Test fun `incomplete resolved metadata is not used for guessed catalog searches`() = kotlinx.coroutines.runBlocking {
        val incomplete = MusicSearch.Track(MusicSearch.Service.YOUTUBE_MUSIC, "dQw4w9WgXcQ", "Echoes", "", null,
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        var called = false
        val result = MusicSearch.aggregateResolved(incomplete) { _, _ ->
            called = true
            emptyList()
        }.single()
        assertFalse(called)
        assertEquals("music-metadata-incomplete", result.issue)
    }

    @Test fun `Streamrip Deezer metadata rows preserve only allowlisted short preview URLs`() {
        val payload = JSONObject("""{"data":[{"id":123,"title":"Track","artist":{"name":"Artist"},"preview":"https://cdns-preview-7.dzcdn.net/stream/sample.mp3","album":{"cover_xl":"https://e-cdns-images.dzcdn.net/images/cover/art.jpg"}}]}""")
        val track = MusicSearch.parseDeezer(payload).single()
        assertEquals("123", track.id)
        assertEquals("Track", track.title)
        assertEquals("Artist", track.artist)
        assertEquals("https://cdns-preview-7.dzcdn.net/stream/sample.mp3", track.previewUrl)
        assertEquals("https://www.deezer.com/track/123", track.url)
        val untrusted = JSONObject("""{"data":[{"id":124,"title":"Track","preview":"https://evil.invalid/full-track.mp3"}]}""")
        assertNull(MusicSearch.parseDeezer(untrusted).single().previewUrl)
        val normalizedBridgeRow = JSONObject("""{"data":[{"id":"127","title":"Bridge row","artist":"Bridge artist","cover":"https://e-cdns-images.dzcdn.net/images/cover/bridge.jpg","metadata_sources":{"title":"deezer.search.title","artist":"deezer.artist.name","cover":"deezer.album.cover_xl"}}]}""")
        val bridgeTrack = MusicSearch.parseDeezer(normalizedBridgeRow).single()
        assertEquals("Bridge artist", bridgeTrack.artist)
        assertEquals("https://e-cdns-images.dzcdn.net/images/cover/bridge.jpg", bridgeTrack.cover)
        assertEquals("deezer.artist.name", bridgeTrack.metadataSources["artist"])
        assertEquals("deezer.album.cover_xl", bridgeTrack.metadataSources["cover"])
        val canonicalCdn = JSONObject("""{"data":[{"id":"128","title":"CDN row","cover":"https://cdn-images.dzcdn.net/images/cover/canonical.jpg","metadata_sources":{"cover":"deezer.search.album.cover_xl"}}]}""")
        assertEquals("https://cdn-images.dzcdn.net/images/cover/canonical.jpg", MusicSearch.parseDeezer(canonicalCdn).single().cover)
        val untrustedCover = JSONObject("""{"data":[{"id":125,"title":"Track","album":{"cover_xl":"https://evil.invalid/cover.jpg"}}]}""")
        val noCover = MusicSearch.parseDeezer(untrustedCover).single()
        assertNull(noCover.cover)
        assertEquals("unavailable:deezer.album-cover-empty", noCover.metadataSources["cover"])
        val mediumCover = JSONObject("""{"data":[{"id":126,"title":"Track","album":{"cover_medium":"https://e-cdns-images.dzcdn.net/images/cover/medium.jpg"}}]}""")
        assertEquals("https://e-cdns-images.dzcdn.net/images/cover/medium.jpg", MusicSearch.parseDeezer(mediumCover).single().cover)
    }

    @Test fun `soundcloud search never accepts arbitrary extractor URLs`() {
        val tracks = MusicSearch.parseSoundCloud(JSONObject("""{"entries":[{"id":"1","title":"Good","url":"https://soundcloud.com/artist/track?utm_source=share"},{"id":"2","url":"https://evil.invalid/file"}]}"""))
        assertEquals(1, tracks.size)
        assertFalse(tracks.single().url.contains("utm_source"))
        assertEquals("unavailable:yt-dlp.extractor.thumbnail-empty", tracks.single().metadataSources["cover"])
        val unsafeThumbnail = JSONObject("""{"entries":[{"id":"3","title":"No image","url":"https://soundcloud.com/artist/no-image","thumbnail":"https://evil.invalid/c.jpg"}]}""")
        val untrusted = MusicSearch.parseSoundCloud(unsafeThumbnail).single()
        assertNull(untrusted.cover)
        assertEquals("unavailable:yt-dlp.extractor.thumbnail-empty", untrusted.metadataSources["cover"])
        val detailEntry = JSONObject("""{"id":"4","title":"Detail","uploader":"Owner","url":"https://soundcloud.com/owner/detail","thumbnail":"https://i1.sndcdn.com/artworks/cover.jpg"}""")
        val detail = MusicSearch.parseSoundCloud(JSONObject().put("entries", org.json.JSONArray().put(detailEntry)),
            sourcePrefix = "yt-dlp.track").single()
        assertEquals("yt-dlp.track.uploader", detail.metadataSources["artist"])
        assertEquals("yt-dlp.track.thumbnail", detail.metadataSources["cover"])
        val thumbnailList = JSONObject("""{"entries":[{"id":"5","title":"Thumbnails list","url":"https://soundcloud.com/owner/list","thumbnails":[{"url":"https://evil.invalid/fake.jpg"},{"url":"https://cf-media.sndcdn.com/artwork.jpg"}]}]}""")
        val thumbnailTrack = MusicSearch.parseSoundCloud(thumbnailList).single()
        assertEquals("https://cf-media.sndcdn.com/artwork.jpg", thumbnailTrack.cover)
        assertEquals("yt-dlp.extractor.thumbnails", thumbnailTrack.metadataSources["cover"])
    }
    @Test fun `soundcloud parser supports wider bounded probes without changing UI default`() {
        val entries = org.json.JSONArray()
        for (id in 1..50) entries.put(org.json.JSONObject().put("id", id.toString())
            .put("title", "Track $id").put("url", "https://soundcloud.com/artist/track-$id"))
        val root = JSONObject().put("entries", entries)
        assertEquals(5, MusicSearch.parseSoundCloud(root).size)
        assertEquals(10, MusicSearch.parseSoundCloud(root, 10).size)
        assertEquals(50, MusicSearch.parseSoundCloud(root, 50).size)
        assertThrows(IllegalArgumentException::class.java) { MusicSearch.parseSoundCloud(root, 51) }
    }
}
