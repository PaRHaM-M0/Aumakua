package com.aumakua.app.engine

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The owner-scoped section route and the independent reviewed provider must
 * both request the exact collection; a degraded section route falls back
 * without inventing an owner identity, and a healthy one never pays the
 * second provider a visit. */
class GuestHighlightFallbackTest {
    private val card = """<button data-profile-play="video" data-playback-url="https://video.cdninstagram.com/media/test.mp4?sig=test"><img src="https://img.cdninstagram.com/poster.jpg"></button>"""
    private fun playlist() = JSONArray().put(JSONObject().put("type", "video")
        .put("thumbnailUrl", "https://img.cdninstagram.com/photo.jpg")
        .put("videoUrl", java.util.Base64.getEncoder().encodeToString("https://video.cdninstagram.com/a.mp4".toByteArray()))
        .put("createdTime", 1770000000))

    @Test fun ownerRouteFailureFallsBackToIndependentExactProvider() {
        MockWebServer().use { section ->
            MockWebServer().use { navigation ->
                // Sustained gateway refusal: one bounded retry, then fall back.
                section.enqueue(MockResponse().setResponseCode(502))
                section.enqueue(MockResponse().setResponseCode(502))
                navigation.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>")
                    .setHeader("Set-Cookie", "viewer=PUBLIC_SESSION; Path=/; HttpOnly"))
                navigation.enqueue(MockResponse().setBody(playlist().toString()))
                val (username, items) = guestHighlight("17924033100182948", "realrudyreyes",
                    provider = PublicCollections(section.url("/").toString().trimEnd('/')),
                    navigation = StoryNavigation(navigation.url("/").toString().trimEnd('/')))
                assertEquals("", username)
                assertEquals(1, items.size)
                assertEquals(2, section.requestCount)
                assertEquals(2, navigation.requestCount)
            }
        }
    }

    @Test fun ownerRouteSuccessSkipsIndependentProvider() {
        MockWebServer().use { section ->
            MockWebServer().use { navigation ->
                section.enqueue(MockResponse().setBody(
                    """<section data-viewer-username="realrudyreyes" data-viewer-session="PUBLIC_EPHEMERAL">""" +
                        """<button data-highlight-id="17924033100182948">Reported</button></section>"""))
                section.enqueue(MockResponse().setBody(JSONObject().put("html", card).toString()))
                val (username, items) = guestHighlight("17924033100182948", "realrudyreyes",
                    provider = PublicCollections(section.url("/").toString().trimEnd('/')),
                    navigation = StoryNavigation(navigation.url("/").toString().trimEnd('/')))
                assertEquals("realrudyreyes", username)
                assertEquals(1, items.size)
                assertEquals(2, section.requestCount)
                assertEquals(0, navigation.requestCount)
            }
        }
    }

    @Test fun missingOwnerUsesIndependentProviderDirectly() {
        MockWebServer().use { navigation ->
            navigation.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>"))
            navigation.enqueue(MockResponse().setBody(playlist().toString()))
            val (username, items) = guestHighlight("17924033100182948", null,
                provider = PublicCollections("http://127.0.0.1:1"),
                navigation = StoryNavigation(navigation.url("/").toString().trimEnd('/')))
            assertEquals("", username)
            assertEquals(1, items.size)
            assertTrue(items.single().mediaId.startsWith("storynav:"))
        }
    }
}
