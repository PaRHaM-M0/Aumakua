package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PublicTransportTest {
    @Test fun `unavailable guest search index can use verified exact public profile without touching feed`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<html>Explore</html>"))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""<script>{"user":{"pk":"123","username":"some.user","is_private":false,"full_name":"Some User","profile_pic_url":"https://cdn.example/avatar.jpg"}}</script>"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            assertEquals("some.user", client.searchUsers("@some.user").single().username)
            assertEquals(3, server.requestCount)
            assertEquals("/explore/", server.takeRequest().path)
            assertEquals("/api/graphql", server.takeRequest().path)
            assertEquals("/some.user/", server.takeRequest().path)
        }
    }
    @Test fun `a later enrichment cannot downgrade known 1080 avatar to 150`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"pk":"123","username":"sample","is_private":false,"profile_pic_url":"https://cdn.example/s150x150/a.jpg"}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            val original = SessionApi.Profile("123", "sample", null, "https://cdn.example/full.jpg", false, 42L,
                avatarPixels = 1080L * 1080)
            val enriched = client.enrichedProfile(original)
            assertEquals(original.avatarUrl, enriched.avatarUrl)
            assertEquals(original.avatarPixels, enriched.avatarPixels)
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun `explicit enrichment requests richer data even after HTML identity succeeded`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<script>{"user":{"pk":"123","username":"sample","is_private":false,"profile_pic_url":"https://cdn.example/s150x150/a.jpg"}}</script>"""))
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"pk":"123","username":"sample","is_private":false,"media_count":1201,"hd_profile_pic_url_info":{"url":"https://cdn.example/full.jpg","width":1080,"height":1080}}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            val initial = client.profileMetadata("sample")
            assertNull(initial.mediaCount)
            val enriched = client.enrichedProfile(initial)
            assertEquals(1201L, enriched.mediaCount)
            assertEquals("https://cdn.example/full.jpg", enriched.avatarUrl)
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun `enrichment cannot substitute a different account`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"pk":"999","username":"sample","is_private":false}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            val profile = SessionApi.Profile("123", "sample", null, "https://cdn.example/s150x150/a.jpg", false, null)
            try { client.enrichedProfile(profile); fail("Identity mismatch must not be swallowed") }
            catch (e: AppError.PublicAccessBlocked) { assertEquals("profile-enrichment-identity", e.stage) }
        }
    }
    @Test fun `story GraphQL is anonymous and consumes modern reels media`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"123","items":[]}]}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            assertEquals(0, client.storyReels("123").getJSONObject("reel").getJSONArray("items").length())
            val request = server.takeRequest()
            assertEquals("/api/graphql", request.path)
            assertNull(request.getHeader("Authorization"))
            assertFalse(request.getHeader("Cookie").orEmpty().contains("sessionid="))
            val body = request.body.readUtf8()
            assertTrue(body.contains("29184890191114309"))
        }
    }
    @Test fun `highlight GraphQL edges normalize to tray and preserve real empty result`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"data":{"highlights":{"edges":[{"node":{"id":"42","title":"Travel","user":{"pk":"123"}}}],"page_info":{"has_next_page":false}}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val result = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).highlightTray("123")
            assertEquals("42", result.getJSONArray("tray").getJSONObject(0).getString("id"))
        }
    }
    @Test fun `served HTML profile never needs restricted profile API`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<script type="application/json">{"data":{"user":{"id":"123","username":"sample","is_private":true,"profile_pic_url_hd":"https://cdn.example/photo.jpg","follower_count":24}}}</script>"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val profile = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).profileMetadata("sample")
            assertEquals(24L, profile.followerCount)
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun `profile uses www web endpoint and forwards guest cookie and CSRF context`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().addHeader("Set-Cookie", "csrftoken=guest; Path=/")
                .setBody("""<script>["LSD",[],{"token":"guest-lsd"},1];</script>"""))
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"id":"123","username":"sample","is_private":true,"follower_count":24}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            assertEquals("123", client.profile("sample").getString("id"))
            assertEquals("/sample/", server.takeRequest().path)
            val request = server.takeRequest()
            assertEquals("/api/v1/users/web_profile_info/?username=sample", request.path)
            assertTrue(request.getHeader("Cookie").orEmpty().contains("csrftoken=guest"))
            assertEquals("guest", request.getHeader("X-CSRFToken"))
            assertEquals("guest-lsd", request.getHeader("X-FB-LSD"))
        }
    }
    @Test fun `server guest CSRF wins over bootstrap config without duplicate cookie names`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().addHeader("Set-Cookie", "csrftoken=server-value; Path=/")
                .setBody("""<script>["InstagramSecurityConfig",[],{"csrf_token":"html-value"},1];</script>"""))
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"id":"123","username":"sample","is_private":false}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).profile("sample")
            server.takeRequest()
            val api = server.takeRequest()
            assertEquals("server-value", api.getHeader("X-CSRFToken"))
            assertEquals("csrftoken=server-value", api.getHeader("Cookie"))
        }
        val jar = PublicInstagramClient.guestClient().cookieJar
        val origin = okhttp3.HttpUrl.Builder().scheme("https").host("www.instagram.com").build()
        jar.saveFromResponse(origin, listOf(okhttp3.Cookie.Builder().name("csrftoken").value("old")
            .hostOnlyDomain("www.instagram.com").path("/").build()))
        jar.saveFromResponse(origin, listOf(okhttp3.Cookie.Builder().name("csrftoken").value("new")
            .domain("instagram.com").path("/").build()))
        assertEquals(listOf("new"), jar.loadForRequest(origin).map { it.value })
    }
    @Test fun `HTTP 403 is an explicit anonymous-access denial not missing profile or empty success`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            try {
                PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).publicJson("/api/v1/test/")
                fail("Expected denial")
            } catch (e: AppError.PublicAccessBlocked) { assertEquals("public-profile-media-http-403", e.stage) }
        }
    }
    @Test fun `server date cooldown persists across recreated clients and refresh sends no request`() {
        MockWebServer().use { server ->
            val now = 1_700_000_000_000L
            var saved = 0L
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "Tue, 14 Nov 2023 22:15:00 GMT"))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            fun client() = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base,
                cooldown = RequestCooldown({ now }, { saved }, { saved = it }))
            try { client().publicJson("/api/v1/test/"); fail() } catch (_: AppError.RateLimited) { }
            val restarted = client()
            restarted.invalidateProfile(null)
            try { restarted.publicJson("/api/v1/test/"); fail() } catch (_: AppError.RateLimited) { }
            assertEquals(1_700_000_100_000L, saved)
            assertEquals("No second network request during server cooldown", 1, server.requestCount)
        }
    }
    @Test fun `expired cooldown permits one normal request and successful recovery`() {
        MockWebServer().use { server ->
            var now = 1000L
            var saved = 0L
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "2"))
            server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            fun client() = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base,
                cooldown = RequestCooldown({ now }, { saved }, { saved = it }))
            try { client().publicJson("/api/v1/test/"); fail() } catch (_: AppError.RateLimited) { }
            now = 2999
            try { client().publicJson("/api/v1/test/"); fail() } catch (_: AppError.RateLimited) { }
            assertEquals(1, server.requestCount)
            now = 3000
            assertEquals("ok", client().publicJson("/api/v1/test/").getString("status"))
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun `successful feed page is shared until explicit refresh`() {
        MockWebServer().use { server ->
            val body = """{"data":{"user":{"edge_owner_to_timeline_media":{"edges":[],"page_info":{"has_next_page":false}}}}}"""
            server.enqueue(MockResponse().setBody(body)); server.enqueue(MockResponse().setBody(body)); server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            client.feed("123", null).put("mutated", true)
            assertFalse(client.feed("123", null).has("mutated"))
            assertEquals(1, server.requestCount)
            client.invalidateProfile("sample")
            client.feed("123", null)
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun `HTTP 429 remains rate limited rather than triggering more retries`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429)); server.start()
            val base = server.url("/").toString().trimEnd('/')
            try {
                PublicInstagramClient(PublicInstagramClient.guestClient(), base, base).profile("sample")
                fail("Expected rate limit")
            } catch (_: AppError.RateLimited) { assertEquals(1, server.requestCount) }
        }
    }
    @Test fun `denied guest connection is not hammered by repeated profile retries`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setResponseCode(403)); server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            repeat(3) {
                try { client.profileMetadata("sample"); fail("Expected access denial") }
                catch (_: AppError.PublicAccessBlocked) { }
            }
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun `HTML denial does not suppress independent public profile API`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""{"data":{"user":{"id":"123","username":"sample","is_private":false}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            assertEquals("123", client.profileMetadata("sample").id)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `guest feed uses embedded first page and Relay page id for next cursor`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<script type="application/json">{"xig_user_by_username":{
                "pk":"123","id":"opaque-page-id","username":"sample","is_private":false,
                "profile_pic_url":"https://cdn.example/a.jpg","polaris_ordered_timeline_connection":{
                "edges":[{"node":{"code":"ABC","id":"42"}}],"page_info":{"has_next_page":true,"end_cursor":"next"}}}}</script>"""))
            server.enqueue(MockResponse().setBody("""{"data":{"node":{"polaris_ordered_timeline_connection":{
                "edges":[],"page_info":{"has_next_page":false}}}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            val profile = client.profileMetadata("sample")
            assertEquals("123", profile.id)
            val first = client.feed("123", null)
            assertTrue(first.getJSONArray("items").getJSONObject(0).getBoolean("__aumakua_summary"))
            assertEquals(1, server.requestCount)
            assertFalse(client.feed("123", "next").getBoolean("more_available"))
            server.takeRequest()
            val request = server.takeRequest()
            assertEquals("/api/graphql", request.path)
            assertEquals("POST", request.method)
            val body = request.body.readUtf8()
            assertTrue(body.contains("28904005159232689"))
            assertTrue(java.net.URLDecoder.decode(body, "UTF-8").contains("opaque-page-id"))
            assertNull(request.getHeader("Cookie"))
        }
    }
    @Test fun `deferred guest first page uses retained opaque identity without legacy hash`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""<script>{"xig_user_by_username":{"pk":"123","id":"opaque-deferred","username":"sample","is_private":false}}</script>"""))
            server.enqueue(MockResponse().setBody("""{"data":{"node":{"polaris_ordered_timeline_connection":{"edges":[{"node":{"code":"ABC","display_url":"https://cdn.example/cover.jpg"}}],"page_info":{"has_next_page":false}}}}}"""))
            server.start()
            val base = server.url("/").toString().trimEnd('/')
            val client = PublicInstagramClient(PublicInstagramClient.guestClient(), base, base)
            assertEquals("123", client.profileMetadata("sample").id)
            assertEquals("ABC", client.feed("123", null).getJSONArray("items").getJSONObject(0).getString("code"))
            server.takeRequest()
            val request = server.takeRequest()
            assertEquals("/api/graphql", request.path)
            assertTrue(java.net.URLDecoder.decode(request.body.readUtf8(), "UTF-8").contains("opaque-deferred"))
        }
    }

}
