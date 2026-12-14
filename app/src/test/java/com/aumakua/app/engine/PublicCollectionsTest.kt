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
    @Test fun reviewedPreviewFallbackDecodesOnlyToAllowedCdn() {
        fun proxy(value: String) = "https://instacdn.beubagah.com/preview?u=" +
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())
        assertEquals("https://img.cdninstagram.com/poster.jpg", PublicCollections.preview(proxy("https://img.cdninstagram.com/poster.jpg")))
        assertNull(PublicCollections.preview(proxy("https://127.0.0.1/secret")))
        assertNull(PublicCollections.preview(proxy("https://cdninstagram.com.evil.test/p.jpg")))
        assertNull(PublicCollections.preview(proxy("https://img.cdninstagram.com/p.jpg").replace("instacdn.beubagah.com", "evil.test")))
        val image = proxy("https://img.cdninstagram.com/poster.jpg")
        assertNotNull(PublicCollections.items(Jsoup.parse(card.replace("https://img.cdninstagram.com/poster.jpg", image))).single().imageUrl)
    }
    @Test fun directSharedHighlightDoesNotRequireOfficialProfileLookup() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<section data-media-owner='realrudyreyes'>$card${card.replace("test.mp4", "second.mp4")}</section>"))
            val (owner, items) = PublicCollections(server.url("/").toString().trimEnd('/')).highlightLink("17924033100182948")
            assertEquals("realrudyreyes", owner)
            assertEquals(2, items.size)
            val req = server.takeRequest()
            assertNull(req.getHeader("Cookie"))
            assertTrue(java.net.URLDecoder.decode(req.body.readUtf8(), "UTF-8").contains("/stories/highlights/17924033100182948/"))
        }
    }
    @Test fun profileStoriesUseAlreadyReturnedSectionWithoutRedundantLookup() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<section data-viewer-username='realrudyreyes' data-viewer-session='PUBLIC_EPHEMERAL'><div data-profile-section='stories'>$card</div></section>"))
            val stories = PublicCollections(server.url("/").toString().trimEnd('/')).stories("realrudyreyes")
            assertEquals(1, stories.size)
            assertEquals("Do not issue a redundant section request", 1, server.requestCount)
        }
    }
    @Test fun localBusyRetryIsBoundedAndDoesNotRetryRefusal() {
        MockWebServer().use { server ->
            val profile = "<section data-viewer-username='realrudyreyes' data-viewer-session='PUBLIC_EPHEMERAL'><button data-highlight-id='1'>One</button></section>"
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            server.enqueue(MockResponse().setBody(profile))
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "1").setHeader("X-Viewer-Retry-Reason", "local_busy"))
            server.enqueue(MockResponse().setBody(org.json.JSONObject().put("html", card).toString()))
            assertEquals(1, provider.highlight("realrudyreyes", "1").size)
            assertEquals(3, server.requestCount)
            server.enqueue(MockResponse().setBody(profile))
            server.enqueue(MockResponse().setResponseCode(403).setHeader("Retry-After", "1").setHeader("X-Viewer-Retry-Reason", "local_busy"))
            try { provider.highlight("realrudyreyes", "1"); fail("403 must fail closed") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(5, server.requestCount)
        }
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
            } catch (_: AppError.ExpiredStory) { }
            // A tray for a different profile stays a hard access refusal, not an expiry claim.
            server.enqueue(MockResponse().setBody("<div data-viewer-username='someone_else'></div>"))
            try {
                PublicCollections(server.url("/").toString().trimEnd('/')).story("realrudyreyes", "4051471733541466264")
                fail("A foreign tray must never substitute for an exact link")
            } catch (_: AppError.PublicAccessBlocked) { }
        }
    }
    @Test fun exactStoryGoneAtProviderReportsExpiredNotGenericBlock() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            try {
                PublicCollections(server.url("/").toString().trimEnd('/')).story("nealsoltani", "4051165640632907614")
                fail("A vanished story must be reported as expired")
            } catch (_: AppError.ExpiredStory) { }
        }
    }
    @Test fun transientGatewayRefusalIsRetriedOnceThenFailsClosed() {
        MockWebServer().use { server ->
            val profile = """<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL">""" +
                """<div data-profile-section="stories">$card</div></section>"""
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setBody(profile))
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            assertEquals(1, provider.stories("realrudyreyes").size)
            assertEquals(2, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setResponseCode(502))
            try { provider.stories("realrudyreyes"); fail("Sustained gateway failure must fail closed") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(4, server.requestCount)
            // Bare503 without an explicit Retry-After carries no instruction: fail closed at once.
            server.enqueue(MockResponse().setResponseCode(503))
            try { provider.stories("realrudyreyes"); fail("Bare503 must fail closed") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(5, server.requestCount)
        }
    }
    @Test fun serverRetryAfterIsHonoredOnceBeforeRetrying() {
        MockWebServer().use { server ->
            val profile = """<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL">""" +
                """<div data-profile-section="stories">$card</div></section>"""
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "1"))
            server.enqueue(MockResponse().setBody(profile))
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            assertEquals(1, provider.stories("realrudyreyes").size)
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun storiesSurviveHighlightTrayPaginationFailure() {
        MockWebServer().use { server ->
            val profile = """<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL">""" +
                """<div data-profile-section="stories">$card</div>""" +
                """<button data-highlight-id="1">One</button>""" +
                """<button data-profile-load="highlights" data-profile-cursor="next"></button></section>"""
            server.enqueue(MockResponse().setBody(profile))
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            // Stories come from the section already returned on the profile page.
            assertEquals(1, provider.stories("realrudyreyes").size)
            assertEquals(1, server.requestCount)
            // Only highlight consumers pay for the tray's section route, and it fails closed.
            server.enqueue(MockResponse().setBody(profile))
            server.enqueue(MockResponse().setResponseCode(503))
            try { provider.highlights("realrudyreyes"); fail("Tray pagination must fail closed") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(3, server.requestCount)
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
    @Test fun paginatesHighlightTrayBeforeReturningAndRejectsRepeatedCursors() {
        MockWebServer().use { server ->
            val first = """<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL"><button data-highlight-id="1">One</button><button data-profile-load="highlights" data-profile-cursor="next"></button></section>"""
            server.enqueue(MockResponse().setBody(first))
            server.enqueue(MockResponse().setBody(org.json.JSONObject().put("html", "<button data-highlight-id='2'>Two</button>").toString()))
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            assertEquals(listOf("1", "2"), provider.highlights("realrudyreyes").map { it.id })
            server.enqueue(MockResponse().setBody(first))
            server.enqueue(MockResponse().setBody(org.json.JSONObject().put("html", "<button data-profile-load='highlights' data-profile-cursor='next'></button>").toString()))
            try { provider.highlights("realrudyreyes"); fail("Repeated cursor must not return partial tray") }
            catch (_: AppError.PublicAccessBlocked) { }
        }
    }
    @Test fun ownerMismatchAndAmbiguousExactStoryFailClosed() {
        MockWebServer().use { server ->
            val provider = PublicCollections(server.url("/").toString().trimEnd('/'))
            for (html in listOf("<section data-media-owner='someone_else'>$card</section>",
                "<section data-media-owner='realrudyreyes'>$card${card.replace("test.mp4", "second.mp4")}</section>")) {
                server.enqueue(MockResponse().setBody(html))
                try { provider.story("realrudyreyes", "4051471733541466264"); fail("Must reject ambiguous attribution") }
                catch (_: AppError.PublicAccessBlocked) { }
            }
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
