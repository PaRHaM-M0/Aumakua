package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PublicCollectionRouterTest {
    @Test fun `foreign cached owner uses independently verified alternate without passing cookies`() {
        MockWebServer().use { primary -> MockWebServer().use { alternate ->
            primary.enqueue(MockResponse().setBody("""<meta name='csrf-token' content='PUBLIC'><section v-bind:user-info-prop='{"id":"111","username":"wrong_owner","isPrivate":false}'></section>"""))
            alternate.enqueue(MockResponse().setBody("""<section data-viewer-username='requested_user' data-viewer-session='PUBLIC'><div data-profile-section='stories'><button data-profile-play='image' data-playback-url='https://img.cdninstagram.com/actual.jpg'><img src='https://img.cdninstagram.com/actual.jpg'></button></div></section>"""))
            val router = PublicCollectionRouter(StoryNavigation(primary.url("/").toString().trimEnd('/')),
                PublicCollections(alternate.url("/").toString().trimEnd('/')))
            assertEquals("https://img.cdninstagram.com/actual.jpg", router.stories("requested_user").single().imageUrl)
            assertNull(primary.takeRequest().getHeader("Cookie"))
            val request = alternate.takeRequest()
            assertNull(request.getHeader("Cookie"))
            assertTrue(request.body.readUtf8().contains("requested_user"))
        } }
    }
    @Test fun `rate limit privacy and HTTP refusal never switch public transports`() {
        for (response in listOf(MockResponse().setResponseCode(429), MockResponse().setResponseCode(403),
            MockResponse().setBody("""<meta name='csrf-token' content='PUBLIC'><section v-bind:user-info-prop='{"id":"111","username":"requested_user","isPrivate":true}'></section>"""))) {
            MockWebServer().use { primary -> MockWebServer().use { alternate ->
                primary.enqueue(response)
                val router = PublicCollectionRouter(StoryNavigation(primary.url("/").toString().trimEnd('/')),
                    PublicCollections(alternate.url("/").toString().trimEnd('/')))
                try { router.stories("requested_user"); fail("must refuse") } catch (_: AppError) { }
                assertEquals(0, alternate.requestCount)
            } }
        }
    }
}
