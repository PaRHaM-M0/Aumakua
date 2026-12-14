package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class PublicCollectionsTest {
    private val card = """<button data-profile-play="video" data-playback-url="https://video.cdninstagram.com/media/test.mp4?sig=test"><img src="https://img.cdninstagram.com/poster.jpg"></button>"""
    @Test fun rejectsUnreviewedMediaAndNeverFollowsRedirect() {
        for (url in listOf("http://video.cdninstagram.com/a", "https://127.0.0.1/a", "https://cdninstagram.com.evil.test/a", "https://user:password@cdninstagram.com/a", "https://cdninstagram.com:444/a"))
            assertNull(PublicCollections.media(url))
    }
    @Test fun stableOpaqueIdentityIsNotInventedNumericId() {
        val first = PublicCollections.items(Jsoup.parse(card)).single()
        val second = PublicCollections.items(Jsoup.parse(card.replace("sig=test", "sig=renewed"))).single()
        assertEquals(first.mediaId, second.mediaId)
        assertTrue(first.mediaId.startsWith("viewer:"))
        assertNotNull(first.providerKey)
        assertTrue(first.isVideo)
    }
    @Test fun exactLinkRequiresSingleOwnerScopedMediaNotProfileTray() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<section data-media-owner='realrudyreyes'>$card</section>"))
            val result = PublicCollections(server.url("/").toString().trimEnd('/')).story("realrudyreyes", "4051471733541466264")
            assertEquals("4051471733541466264", result.mediaId)
            val request = server.takeRequest()
            assertNull(request.getHeader("Cookie"))
            val body = java.net.URLDecoder.decode(request.body.readUtf8(), "UTF-8")
            assertTrue(body.contains("url=https://www.instagram.com/stories/realrudyreyes/4051471733541466264/"))
            server.enqueue(MockResponse().setBody("<div data-viewer-username='realrudyreyes' data-media-owner='realrudyreyes'>$card</div>"))
            try {
                PublicCollections(server.url("/").toString().trimEnd('/')).story("realrudyreyes", "4051471733541466264")
                fail("A tray must never substitute for an exact link")
            } catch (_: AppError.PublicAccessBlocked) { }
        }
    }
    @Test fun highlightsUsePublicSessionAndPaginateWithoutCookies() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL"><button data-highlight-id="17888941602399281">Title</button></section>"""))
            server.enqueue(MockResponse().setBody(org.json.JSONObject().put("html", "$card<button data-profile-cursor='page2'></button>").toString()))
            server.enqueue(MockResponse().setBody(org.json.JSONObject().put("html", card.replace("test.mp4", "second.mp4")).toString()))
            val result = PublicCollections(server.url("/").toString().trimEnd('/')).highlight("realrudyreyes", "17888941602399281")
            assertEquals(2, result.size)
            repeat(3) { assertNull(server.takeRequest().getHeader("Cookie")) }
        }
    }
    @Test fun refusesUnlistedHighlightWithoutRequestingItsMedia() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL"></section>"""))
            try {
                PublicCollections(server.url("/").toString().trimEnd('/')).highlight("realrudyreyes", "999")
                fail("Unlisted collection")
            } catch (_: AppError.NotFound) { }
            assertEquals(1, server.requestCount)
        }
    }
}
