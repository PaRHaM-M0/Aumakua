package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.engine.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Offline transports: synthetic credentials must NEVER reach a guest/public request. */
@RunWith(AndroidJUnit4::class)
class InstagramRoutingTest {
    private fun response(request: Request, body: String) = Response.Builder().request(request)
        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .body(body.toResponseBody("application/json".toMediaType())).build()

    private fun guest(privateProfile: Boolean) = PublicInstagramClient(OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        assertNull(request.header("Cookie"))
        assertNull(request.header("Authorization"))
        val body = when {
            request.url.encodedPath == "/sample/" -> """<script type="application/json">{"xig_user_by_username":{
                "pk":"123","id":"opaque","username":"sample","is_private":$privateProfile,
                "profile_pic_url":"https://cdn.example/avatar.jpg","follower_count":24}}</script>"""
            request.url.encodedPath == "/api/graphql" -> {
                val body = request.body?.let { okio.Buffer().also { buffer -> it.writeTo(buffer) }.readUtf8() }.orEmpty()
                when {
                    body.contains("28904005159232689") -> """{"data":{"node":{"polaris_ordered_timeline_connection":{"edges":[],"page_info":{"has_next_page":false}}}}}"""
                    body.contains("26970053832668570") -> """{"data":{"highlights":{"edges":[],"page_info":{"has_next_page":false}}}}"""
                    body.contains("28036671149327607") -> """{"data":{"user":{"pk":"123","username":"sample","is_private":$privateProfile,"media_count":0,"profile_pic_url":"https://cdn.example/avatar.jpg"}}}"""
                    else -> """{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[]}}}"""
                }
            }
            request.url.encodedPath.contains("web_profile_info") ->
                """{"data":{"user":{"pk":"123","username":"sample","is_private":$privateProfile,"media_count":0,"profile_pic_url":"https://cdn.example/avatar.jpg"}}}"""
            request.url.encodedPath.contains("graphql/query") -> """{"data":{"user":{"timeline":{"edges":[],"page_info":{"has_next_page":false}}}}}"""
            request.url.encodedPath.contains("/story/") -> """{"reel":null}"""
            request.url.encodedPath.contains("/highlights/") -> """{"items":[]}"""
            request.url.encodedPath.contains("/info/") -> """{"user":{"pk":"123","username":"sample","profile_pic_url":"https://cdn.example/avatar.jpg"}}"""
            else -> throw AssertionError("Unexpected guest endpoint")
        }
        response(request, body)
    }.build())

    @Test fun loggedInPublicProfileFeedStoriesHighlightsAndAvatarNeverUseAccountTransport() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        try {
            store.save(SessionStore.Session("offline", "999", mapOf("sessionid" to "SYNTHETIC_TEST_ONLY")))
            var publicCollectionCalls = 0
            val api = SessionApi(store, guest(false), publicCollections = {
                PublicCollectionRouter(StoryNavigation(transport = { request ->
                    publicCollectionCalls++
                    assertNull("Public collection transport must have no account cookies", request.header("Cookie"))
                    response(request, when (request.url.encodedPath) {
                        "/en/user/sample" -> """<meta name='csrf-token' content='PUBLIC'><div v-bind:user-info-prop='{"id":"123","username":"sample","isPrivate":false}'></div>"""
                        "/mystorysaver-data/get-user-last-stories" -> """{"lastStories":[]}"""
                        "/mystorysaver-data/get-user-highlights" -> "[]"
                        else -> throw AssertionError("Unexpected public collection request")
                    })
                }))
            }) { _, _ -> throw AssertionError("Public request used account transport") }
            val profile = api.profileByUsername("sample")
            assertFalse(profile.isPrivate)
            assertTrue(api.allPosts(profile).isEmpty())
            assertTrue(api.activeStories("sample").isEmpty())
            assertTrue(api.highlights("sample").isEmpty())
            assertEquals("sample", api.avatarMedia(profile).ownerUsername)
            assertEquals("Both public categories use the same account-independent route", 4, publicCollectionCalls)
        } finally { store.clear() }
    }

    @Test fun publicBrowsingReturnsFirstPageWithoutResolvingEveryPostOrUsingAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        var calls = 0
        val guest = PublicInstagramClient(OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            assertNull(chain.request().header("Cookie"))
            assertEquals("/sample/", chain.request().url.encodedPath)
            response(chain.request(), """<script type="application/json">{"xig_user_by_username":{
                "pk":"123","id":"opaque","username":"sample","is_private":false,
                "polaris_ordered_timeline_connection":{"edges":[{"node":{"code":"ABC","id":"42",
                "media_type":8,"carousel_media_count":3,"display_url":"https://cdn.example/thumb.jpg",
                "coauthor_producers":[{"user":{"username":"sample"}}]}}],"page_info":{"has_next_page":true,"end_cursor":"next"}}}}</script>""")
        }.build())
        try {
            store.save(SessionStore.Session("offline", "999", mapOf("sessionid" to "SYNTHETIC_TEST_ONLY")))
            val api = SessionApi(store, guest) { _, _ -> throw AssertionError("No account fallback") }
            val profile = api.profileByUsername("sample")
            val page = api.profilePostsPage(profile)
            assertEquals(1, calls)
            assertEquals("next", page.nextCursor)
            assertEquals("ABC", page.posts.single().shortcode)
            assertTrue("A summary must not queue its thumbnail as a complete post", page.posts.single().items.isEmpty())
            assertEquals("Carousel media count survives summary-only feed metadata", 3,
                page.posts.single().sourceItemCount)
            assertEquals(listOf("sample"), page.posts.single().collaborators)
            assertEquals("https://cdn.example/thumb.jpg", page.posts.single().thumbUrl)
        } finally { store.clear() }
    }

    @Test fun selectedProfileCoauthorSummaryResolvesEvenWhenCanonicalPostOmitsCoauthorList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        val client = PublicInstagramClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertNull("Coauthor resolution stays guest-only", request.header("Cookie"))
            val body = when {
                request.url.encodedPath.startsWith("/graphql/query/") -> """{"edges":[{"node":{"id":"4200000000000000000","code":"SharedCode","media_type":1,
                    "user":{"pk":"456","username":"original.owner"},
                    "coauthor_producers":[{"user":{"username":"sample"}}],
                    "display_url":"https://cdn.example/summary.jpg"}}],
                    "page_info":{"has_next_page":false}}"""
                request.url.encodedPath == "/sample/" -> """<script type="application/json">{"xig_user_by_username":{
                    "pk":"123","id":"opaque","username":"sample","is_private":false,
                    "profile_pic_url":"https://cdn.example/avatar.jpg",
                    "polaris_ordered_timeline_connection":{"edges":[{"node":{"id":"4200000000000000000","code":"SharedCode","media_type":1,
                        "user":{"pk":"456","username":"original.owner"},
                        "coauthor_producers":[{"user":{"username":"sample"}}],
                        "display_url":"https://cdn.example/summary.jpg"}}],"page_info":{"has_next_page":false}}}}</script>"""
                request.url.encodedPath == "/p/SharedCode/" -> """<script>window._sharedData = {"shortcode_media":{
                    "id":"4200000000000000000","shortcode":"SharedCode","media_type":1,
                    "owner":{"id":"456","username":"original.owner"},
                    "display_url":"https://cdn.example/shared.jpg"}};</script>"""
                else -> throw AssertionError("Unexpected collaborative-post request: ${request.url.encodedPath}")
            }
            response(request, body)
        }.build())
        try {
            val api = SessionApi(store, client)
            val profile = api.profileByUsername("sample")
            val summary = api.profilePostsPage(profile).posts.single()
            assertTrue("Profile feed should retain a summary tile until selected", summary.items.isEmpty())
            assertEquals("Coauthor identity should come from the selected profile feed", listOf("sample"), summary.collaborators)

            val resolved = api.resolveBrowserPost(summary)
            assertEquals("Selected profile must remain the canonical download owner", "sample", resolved.ownerUsername)
            assertEquals("Profile-feed coauthor confirmation must survive canonical resolution", listOf("sample"), resolved.collaborators)
            assertEquals("Canonical post media should be resolved", "https://cdn.example/shared.jpg", resolved.items.single().imageUrl)
        } finally { store.clear() }
    }

    @Test fun profileReelsSummaryResolvesThroughReelPermalinkAndKeepsVideoMedia() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        val client = PublicInstagramClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertNull("Reels browsing remains guest-only", request.header("Cookie"))
            val body = when {
                request.url.encodedPath == "/sample/" -> """<script type="application/json">{"xig_user_by_username":{
                    "pk":"123","id":"opaque","username":"sample","is_private":false}}</script>"""
                request.url.encodedPath == "/graphql/query" -> """{"data":{"xdt_api__v1__clips__user__connection_v2":{
                    "edges":[{"node":{"media":{"id":"4200000000000000002","code":"SharedReel","media_type":2,
                    "user":{"pk":"123","username":"sample"},"video_versions":[{"url":"https://cdn.example/reel.mp4","width":720,"height":1280}],
                    "image_versions2":{"candidates":[{"url":"https://cdn.example/reel.jpg","width":720,"height":1280}]}}}}],
                    "page_info":{"has_next_page":false}}}}"""
                request.url.encodedPath == "/p/SharedReel/" -> """<script>window._sharedData = {"shortcode_media":{
                    "id":"4200000000000000002","shortcode":"SharedReel","is_video":true,
                    "owner":{"id":"123","username":"sample"},"video_url":"https://cdn.example/reel.mp4",
                    "display_url":"https://cdn.example/reel.jpg"}};</script>"""
                else -> throw AssertionError("Unexpected profile Reel request: ${request.url.encodedPath}")
            }
            response(request, body)
        }.build())
        try {
            val api = SessionApi(store, client)
            val profile = SessionApi.Profile("123", "sample", null, null, false, 1)
            val summary = api.profilePostsPage(profile, reels = true).posts.single()
            assertEquals(PostType.REEL, summary.type)
            assertTrue(summary.items.isEmpty())

            val resolved = api.resolveBrowserPost(summary)
            assertEquals(PostType.REEL, resolved.type)
            assertTrue(resolved.permalink.contains("/reel/SharedReel/"))
            assertTrue(resolved.items.single().isVideo)
            assertEquals("https://cdn.example/reel.mp4", resolved.items.single().videoVariants.first().url)
        } finally { store.clear() }
    }

    @Test fun privateFeedRequiresVerifiedFollowingBeforeAnyAuthenticatedMediaRequest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        try {
            store.save(SessionStore.Session("offline", "999", mapOf("sessionid" to "SYNTHETIC_TEST_ONLY")))
            for (following in listOf(false, true)) {
                val calls = mutableListOf<String>()
                val api = SessionApi(store, guest(true), accountWebRequest = { request ->
                    calls.add(request.url.encodedPath)
                    assertTrue("Permission must be checked before media query", following)
                    assertTrue(request.header("Cookie").orEmpty().contains("SYNTHETIC_TEST_ONLY"))
                    response(request, if (request.method == "GET")
                        """<script>["DTSGInitialData",[],{"token":"TEST_DTSG"},1];{"IG_USER_EIMU":"456789"}</script>"""
                    else """{"data":{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[],"page_info":{"has_next_page":false}}}}""")
                }, accountGet = { url, headers ->
                    val request = Request.Builder().url(url).build()
                    calls.add(request.url.encodedPath)
                    assertTrue(headers["Cookie"].orEmpty().contains("SYNTHETIC_TEST_ONLY"))
                    assertTrue("Only permission lookup uses this transport", url.contains("friendships/show"))
                    response(request, """{"following":$following}""")
                })
                try {
                    assertTrue(api.allPosts("sample").isEmpty())
                    assertTrue(following)
                } catch (_: AppError.PrivateContent) { assertFalse(following) }
                assertEquals("/api/v1/friendships/show/123/", calls.first())
                assertEquals(if (following) 3 else 1, calls.size)
                if (following) assertEquals("/api/graphql", calls.last())
            }
        } finally { store.clear() }
    }
}
