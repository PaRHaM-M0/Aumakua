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
            val api = SessionApi(store, guest(false)) { _, _ -> throw AssertionError("Public request used account transport") }
            val profile = api.profileByUsername("sample")
            assertFalse(profile.isPrivate)
            assertTrue(api.allPosts(profile).isEmpty())
            assertTrue(api.activeStories("sample").isEmpty())
            assertTrue(api.highlights("sample").isEmpty())
            assertEquals("sample", api.avatarMedia(profile).ownerUsername)
        } finally { store.clear() }
    }

    @Test fun privateFeedRequiresVerifiedFollowingBeforeAnyAuthenticatedMediaRequest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SessionStore(context)
        try {
            store.save(SessionStore.Session("offline", "999", mapOf("sessionid" to "SYNTHETIC_TEST_ONLY")))
            for (following in listOf(false, true)) {
                val calls = mutableListOf<String>()
                val api = SessionApi(store, guest(true)) { url, headers ->
                    val request = Request.Builder().url(url).build()
                    calls.add(request.url.encodedPath)
                    assertTrue(headers["Cookie"].orEmpty().contains("SYNTHETIC_TEST_ONLY"))
                    response(request, if (url.contains("friendships/show")) """{"following":$following}"""
                        else """{"items":[],"more_available":false}""")
                }
                try {
                    assertTrue(api.allPosts("sample").isEmpty())
                    assertTrue(following)
                } catch (_: AppError.PrivateContent) { assertFalse(following) }
                assertEquals("/api/v1/friendships/show/123/", calls.first())
                assertEquals(if (following) 2 else 1, calls.size)
                if (following) assertEquals("/api/v1/feed/user/123/", calls.last())
            }
        } finally { store.clear() }
    }
}
