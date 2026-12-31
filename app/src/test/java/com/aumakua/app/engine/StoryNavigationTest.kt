package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StoryNavigationTest {
    private fun playlist() = JSONArray().put(JSONObject().put("type", "video")
        .put("thumbnailUrl", "https://img.cdninstagram.com/photo.jpg")
        .put("videoUrl", java.util.Base64.getEncoder().encodeToString("https://video.cdninstagram.com/a.mp4".toByteArray()))
        .put("createdTime", 1770000000))

    @Test fun videoWithoutOptionalPosterStillHasAValidDownloadRendition() {
        val item = JSONObject().put("type", "video").put("url", "https://video.cdninstagram.com/play.mp4")
        val result = StoryNavigation.parse(JSONArray().put(item)).single()
        assertTrue(result.isVideo)
        assertNull(result.imageUrl)
        assertEquals("https://video.cdninstagram.com/play.mp4", result.videoUrl)
    }

    @Test fun photoCanUseServedImageUrlButNeverAnUnreviewedOrigin() {
        val item = JSONObject().put("type", "image").put("url", "https://img.cdninstagram.com/photo.jpg")
        assertEquals("https://img.cdninstagram.com/photo.jpg", StoryNavigation.parse(JSONArray().put(item)).single().imageUrl)
        item.put("url", "https://unreviewed.invalid/photo.jpg")
        try { StoryNavigation.parse(JSONArray().put(item)); fail("Unreviewed media origin") }
        catch (_: AppError.PublicAccessBlocked) { }
    }

    @Test fun requestsExactReportedCollectionWithOnlySiteIssuedPublicCookies() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>").setHeader("Set-Cookie", "viewer=PUBLIC_SESSION; Path=/; HttpOnly"))
            server.enqueue(MockResponse().setBody(playlist().toString()))
            val items = StoryNavigation(server.url("/").toString().trimEnd('/')).highlight("17924033100182948")
            assertEquals(1, items.size)
            assertTrue(items.single().mediaId.startsWith("storynav:"))
            assertEquals("https://video.cdninstagram.com/a.mp4", items.single().videoUrl)
            val home = server.takeRequest()
            assertNull(home.getHeader("Cookie"))
            val api = server.takeRequest()
            assertEquals("/get-highlight-stories", api.path)
            assertEquals("PUBLIC_CSRF", api.getHeader("X-CSRF-TOKEN"))
            assertEquals("viewer=PUBLIC_SESSION", api.getHeader("Cookie"))
            assertEquals("highlight:17924033100182948", JSONObject(api.body.readUtf8()).getString("highlightId"))
        }
    }
    @Test fun rejectsMalformedAndUnreviewedDecodedMediaWithoutDroppingItems() {
        assertNull(StoryNavigation.decode(java.util.Base64.getEncoder().encodeToString("https://127.0.0.1/a".toByteArray())))
        assertNull(StoryNavigation.decode("https://cdninstagram.com.evil.test/a"))
        val bad = playlist().put(JSONObject().put("type", "video").put("thumbnailUrl", "https://img.cdninstagram.com/p.jpg"))
        try { StoryNavigation.parse(bad); fail("Must not return a partial collection") }
        catch (_: AppError.PublicAccessBlocked) { }
    }
    @Test fun refusesAndStopsWithoutFetchingPlaylistOrFollowingRedirect() {
        for (code in listOf(302, 403, 429)) MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(code).setHeader("Location", server.url("/other")))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).highlight("17924033100182948"); fail("Refusal") }
            catch (_: AppError) { }
            assertEquals(1, server.requestCount)
        }
    }
    private fun profile(username: String = "nealsoltani", isPrivate: Boolean = false) =
        "<meta name='csrf-token' content='PUBLIC_CSRF'><div v-bind:user-info-prop='" +
            JSONObject().put("id", "1428711664").put("username", username).put("isPrivate", isPrivate) + "'></div>"

    private fun stories() = JSONObject().put("lastStories", playlist().also {
        it.getJSONObject(0).put("id", "4051165640632907614_1428711664")
            .put("owner_id", "1428711664").put("taken_at", 1770000000).put("expiring_at", 1770086400)
    })

    @Test fun emptyLazyProviderProfileUsesVerifiedLazyMetadata() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'><div v-bind:user-info-prop='[]'></div>"))
            server.enqueue(MockResponse().setBody("""{"found":true,"isPrivate":false,"accountInfo":{"id":"1428711664","username":"nealsoltani"}}"""))
            server.enqueue(MockResponse().setBody(stories().toString()))
            val provider = StoryNavigation(server.url("/").toString().trimEnd('/'))
            assertEquals("4051165640632907614", provider.story("nealsoltani", "4051165640632907614").mediaId)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun emptyProviderProfileNeverAuthorizesUnknownOrPrivateProfiles() {
        for (privateProfile in listOf(false, true)) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'><div v-bind:user-info-prop='[]'></div>"))
            server.enqueue(MockResponse().setBody(if (privateProfile)
                """{"found":true,"isPrivate":true,"accountInfo":{"id":"1428711664","username":"nealsoltani"}}"""
                else """{"found":true,"accountInfo":{"id":"1428711664","username":"nealsoltani"}}"""))
            val provider = StoryNavigation(server.url("/").toString().trimEnd('/'))
            try { provider.stories("nealsoltani"); fail("Missing privacy cannot become public") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun foreignCachedProfileUsesIndependentPublicIdentityForAnyRequestedUsername() {
        for (username in listOf("alpha.beta", "other_page", "new_account")) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile("foreign_cached_owner")))
            server.enqueue(MockResponse().setBody(stories().toString()))
            val provider = StoryNavigation(server.url("/").toString().trimEnd('/'), profileLookup = {
                assertEquals(username, it)
                SessionApi.Profile("1428711664", it, null, null, false, null)
            })
            assertEquals(1, provider.stories(username).size)
            server.takeRequest()
            val request = server.takeRequest()
            val body = JSONObject(request.body.readUtf8())
            assertEquals(username, body.getString("userName"))
            assertEquals("1428711664", body.getString("instagramUserId"))
            assertNull(request.getHeader("Cookie"))
        }
    }

    @Test fun foreignCachedProfileCannotUseUnknownPrivacyOrAnotherIndependentOwner() {
        for (candidate in listOf(
            SessionApi.Profile("1428711664", "requested_user", null, null, false, null, privacyKnown = false),
            SessionApi.Profile("1428711664", "requested_user", null, null, true, null),
            SessionApi.Profile("1428711664", "wrong_user", null, null, false, null))) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile("foreign_cached_owner")))
            val provider = StoryNavigation(server.url("/").toString().trimEnd('/'), profileLookup = { candidate })
            try { provider.stories("requested_user"); fail("Identity/privacy must be verified before media") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun exactStoryUsesCurrentContractAndPreservesVerifiedNumericIdentity() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody(stories().toString()))
            val item = StoryNavigation(server.url("/").toString().trimEnd('/')).story("nealsoltani", "4051165640632907614")
            assertEquals("4051165640632907614", item.mediaId)
            assertEquals(1770086400000L, item.expiry)
            assertEquals("/en/user/nealsoltani", server.takeRequest().path)
            val request = server.takeRequest()
            assertEquals("/mystorysaver-data/get-user-last-stories", request.path)
            assertEquals("PUBLIC_CSRF", request.getHeader("X-CSRF-TOKEN"))
            val body = JSONObject(request.body.readUtf8())
            assertFalse(body.getBoolean("isPrivate"))
            assertEquals("1428711664", body.getString("instagramUserId"))
        }
    }

    @Test fun mismatchedOrPrivateOwnerStopsBeforeMediaRequest() {
        for (page in listOf(profile(isPrivate = true), profile("another_owner"))) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(page))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).stories("nealsoltani"); fail("owner gate") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun absentExactStoryIsNeverReplacedByAnotherCurrentStory() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody(stories().toString()))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).story("nealsoltani", "123"); fail("must not substitute") }
            catch (_: AppError.ExpiredStory) { }
        }
    }

    @Test fun storyOwnerSuffixMismatchAndDuplicateRejectWholeResponse() {
        for (mode in listOf("owner", "suffix", "duplicate")) {
            val items = stories().getJSONArray("lastStories")
            when (mode) {
                "owner" -> items.getJSONObject(0).put("owner_id", "9")
                "suffix" -> items.getJSONObject(0).put("id", "4051165640632907614_9")
                else -> items.put(JSONObject(items.getJSONObject(0).toString()))
            }
            try { StoryNavigation.parseStories(items, "1428711664"); fail("identity gate") }
            catch (_: AppError.PublicAccessBlocked) { }
        }
    }

    @Test fun profileTrayPreservesEveryOriginalHighlightAndValidatesOwner() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject()
                .put("id", "highlight:17924033100182948").put("title", "Original title")
                .put("imageThumbnail", "https://img.cdninstagram.com/cover.jpg")).toString()))
            val tray = StoryNavigation(server.url("/").toString().trimEnd('/')).highlights("nealsoltani")
            assertEquals("17924033100182948", tray.single().id)
            assertEquals("Original title", tray.single().title)
            assertEquals(0, tray.single().mediaCount) // Unknown, not an invented count.
            server.takeRequest()
            assertEquals("/mystorysaver-data/get-user-highlights", server.takeRequest().path)
        }
    }

    @Test fun unlistedHighlightCannotBeSubstitutedOrFetchedUnderAnotherOwner() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody("[]"))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).highlightForUser("nealsoltani", "17924033100182948"); fail("missing collection") }
            catch (_: AppError.NotFound) { }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun originalCacheKeyIdentifiesExactReportedHighlightItemWithoutGuessing() {
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("3970819258341071671".toByteArray())
        val poster = "https://img.cdninstagram.com/photo.jpg?ig_cache_key=$encoded.3"
        assertEquals("3970819258341071671", StoryNavigation.originalMediaId(poster))
        val data = playlist()
        data.getJSONObject(0).put("thumbnailUrl", poster)
        val item = StoryNavigation.parse(data).single()
        assertEquals("3970819258341071671", item.mediaId)
        assertNull(item.providerKey)
        assertTrue(item.isVideo)
    }

    @Test fun malformedAmbiguousAndUnreviewedCacheKeysNeverBecomeOriginalIds() {
        for (url in listOf("https://evil.test/?ig_cache_key=MTIz",
            "https://img.cdninstagram.com/photo.jpg?ig_cache_key=MTIz&ig_cache_key=NDU2",
            "https://img.cdninstagram.com/photo.jpg?ig_cache_key=bm90LWEtbnVtYmVy",
            "https://img.cdninstagram.com/3970819258341071671.jpg")) {
            assertNull(StoryNavigation.originalMediaId(url))
        }
    }

    @Test fun currentTrayImageSchemaAndCurrentPlaylistRouteRemainOwnerBound() {
        MockWebServer().use { server ->
            val tray = JSONArray().put(JSONObject().put("id", "highlight:17924033100182948")
                .put("title", "Exact collection").put("user_id", "1428711664").put("username", "nealsoltani")
                .put("image", "https://img.cdninstagram.com/cover.jpg"))
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody(tray.toString()))
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>"))
            server.enqueue(MockResponse().setBody(playlist().toString()))
            assertEquals(1, StoryNavigation(server.url("/").toString().trimEnd('/'))
                .highlightForUser("nealsoltani", "17924033100182948").size)
            repeat(3) { server.takeRequest() }
            val request = server.takeRequest()
            assertEquals("/mystorysaver-data/get-highlight-stories", request.path)
            assertEquals("highlight:17924033100182948", JSONObject(request.body.readUtf8()).getString("highlightId"))
        }
    }

    @Test fun trayCannotAttributeAnotherOwnersHighlightToRequestedProfile() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(profile()))
            server.enqueue(MockResponse().setBody(JSONArray().put(JSONObject().put("id", "17924033100182948")
                .put("user_id", "9").put("username", "another_owner")
                .put("image", "https://img.cdninstagram.com/cover.jpg")).toString()))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).highlights("nealsoltani"); fail("owner mismatch") }
            catch (_: AppError.PublicAccessBlocked) { }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun emptyOrMalformedSuccessfulPlaylistIsAnUpstreamErrorNotRawUnknownOrSubstitute() {
        for (body in listOf("", "<html>unavailable</html>")) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<meta name='csrf-token' content='PUBLIC_CSRF'>"))
            server.enqueue(MockResponse().setBody(body))
            try { StoryNavigation(server.url("/").toString().trimEnd('/')).highlight("17924033100182948"); fail("invalid playlist") }
            catch (error: AppError.PublicAccessBlocked) {
                assertTrue(error.stage in setOf("storynav-empty-playlist", "storynav-playlist-format"))
            }
            assertEquals(2, server.requestCount)
        }
    }

}
