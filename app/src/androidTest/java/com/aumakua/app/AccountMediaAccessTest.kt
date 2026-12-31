package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.engine.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic session transport only. Never sends test credentials to a real service. */
@RunWith(AndroidJUnit4::class)
class AccountMediaAccessTest {
    private val fixture = SessionStore.Session("offline", "999", mapOf("sessionid" to "SYNTHETIC_TEST_ONLY", "csrftoken" to "FAKE_CSRF"))
    private fun reply(request: Request, text: String) = Response.Builder().request(request)
        .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
        .body(text.toResponseBody("application/json".toMediaType())).build()
    private fun html(private: Boolean = false) = """<script>["DTSGInitialData",[],{"token":"FAKE_DTSG"},1];{"IG_USER_EIMU":"456789"}</script>
        <script type="application/json">{"xig_user_by_username":{"pk":"123","username":"sample","is_private":$private,"media_count":1,"profile_pic_url":"https://cdn.example/s150x150/avatar.jpg"}}</script>"""
    private val image = """{"pk":"55","id":"55","media_type":1,"user":{"pk":"123","username":"sample"},"image_versions2":{"candidates":[{"url":"https://cdn.example/story.jpg","width":1080,"height":1920}]}}"""
    private fun store() = SessionStore(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun followedStoryNativeTextSurvivesDetailAndArchiveConversion() {
        val store = store()
        try {
            store.save(fixture)
            val node = org.json.JSONObject(image).put("caption", org.json.JSONObject().put("text", "Story text"))
                .put("reel_mentions", org.json.JSONArray("""[{"user":{"username":"mentioned"}}]"""))
                .put("story_hashtags", org.json.JSONArray("""[{"hashtag":{"name":"music"}}]"""))
            val api = SessionApi(store, accountGraph = { _, name, variables, _ ->
                assertEquals("PolarisStoriesV3ReelPageStandaloneQuery", name)
                assertEquals("123", variables.getJSONArray("reel_ids_arr").getString(0))
                org.json.JSONObject("""{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[]}}}""").apply {
                    getJSONObject("data").getJSONObject("xdt_api__v1__feed__reels_media").getJSONArray("reels_media")
                        .put(org.json.JSONObject().put("id", "123").put("user", org.json.JSONObject().put("pk", "123"))
                            .put("items", org.json.JSONArray().put(node)))
                }
            })
            val story = api.followedStories("123", "sample").single()
            assertEquals("Story text\n\n@mentioned\n\n#music", story.caption)
            val post = api.storyAsPost("sample", story)
            assertEquals(story.caption, post.caption)
            assertEquals(post.caption, post.toJson().getString("caption"))
        } finally { store.clear() }
    }

    @Test fun appBrowserGraphPathDoesNotRequireNativeCookieReplayOrBootstrapTokens() {
        val store = store()
        try {
            store.save(fixture)
            val calls = mutableListOf<String?>()
            val api = SessionApi(store, publicAccountEnabled = { true }, accountWebRequest = { throw AssertionError("No native browser-cookie replay") },
                accountGraph = { _, name, variables, _ ->
                    calls += name
                    org.json.JSONObject(when (name) {
                        "PolarisSearchBoxRefetchableQuery" -> """{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"sample","is_private":false}}]}}}"""
                        "PolarisProfileStoryHighlightsTrayContentQuery" -> """{"data":{"highlights":{"edges":[{"node":{"id":"highlight:42","title":"Fixture"}}]}}}"""
                        "PolarisStoriesV3ReelPageStandaloneQuery" -> {
                            val id = variables.getJSONArray("reel_ids_arr").getString(0)
                            assertEquals(id.startsWith("highlight:"), variables.getBoolean("is_highlight"))
                            """{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"$id","items":[$image]}]}}}"""
                        }
                        else -> throw AssertionError("Unexpected browser operation")
                    })
                })
            assertEquals("123", api.profileByUsername("sample").id)
            assertEquals("55", api.activeStories("sample").single().mediaId)
            assertEquals("42", api.highlights("sample").single().id)
            assertEquals("55", api.highlightMedia("42").single().mediaId)
            assertEquals(4, calls.size)
        } finally { store.clear() }
    }

    @Test fun followedPrivateStoriesUseBrowserPermissionAndUnfollowedStopsBeforeMedia() {
        val store = store()
        try {
            for (following in listOf(true, false)) {
                store.save(fixture)
                var mediaCalls = 0
                val api = SessionApi(store, publicAccountEnabled = { true },
                    accountWebRequest = { throw AssertionError("No native browser-cookie replay") },
                    accountGet = { _, _ -> throw AssertionError("No legacy native friendship API") },
                    accountGraph = { _, name, _, _ -> org.json.JSONObject(when (name) {
                        "PolarisSearchBoxRefetchableQuery" -> """{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"sample","is_private":true}}]}}}"""
                        "PolarisProfilePageContentQuery" -> """{"data":{"user":{"pk":"123","username":"sample","is_private":true,"friendship_status":{"following":$following}}}}"""
                        "PolarisStoriesV3ReelPageStandaloneQuery" -> {
                            mediaCalls++
                            """{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"123","items":[$image]}]}}}"""
                        }
                        else -> throw AssertionError("Unexpected browser operation")
                    }) })
                if (following) assertEquals("55", api.activeStories("sample").single().mediaId)
                else {
                    try { api.activeStories("sample"); fail("Unfollowed private profile must not expose media") }
                    catch (_: AppError.PrivateContent) { }
                }
                assertEquals(if (following) 1 else 0, mediaCalls)
            }
        } finally { store.clear() }
    }

    @Test fun approvedAccountUsesModernStoriesHighlightsAndAvatarWithoutGuestFallback() {
        val store = store()
        try {
            store.save(fixture)
            val requests = mutableListOf<String>()
            var feedCalls = 0
            val api = SessionApi(store, publicAccountEnabled = { true }, accountWebRequest = { request ->
                assertTrue(Http.canSendSessionCookies(request.url))
                assertTrue(request.header("Cookie").orEmpty().contains("SYNTHETIC_TEST_ONLY"))
                val body = request.body?.let { okio.Buffer().also { buffer -> it.writeTo(buffer) }.readUtf8() }.orEmpty()
                val form = java.net.URLDecoder.decode(body, "UTF-8")
                requests += form
                if (request.method == "POST") {
                    assertTrue(form.contains("fb_dtsg=FAKE_DTSG"))
                    assertFalse(form.contains("__user="))
                    assertTrue(form.contains("av=456789"))
                    assertFalse(form.contains("av=999"))
                    assertEquals("FAKE_CSRF", request.header("X-CSRFToken"))
                }
                reply(request, when {
                    request.method == "GET" -> html()
                    form.contains("26970053832668570") -> """{"data":{"highlights":{"edges":[{"node":{"id":"highlight:42","title":"Travel","user":{"pk":"123"}}}],"page_info":{"has_next_page":false}}}}"""
                    form.contains("29184890191114309") -> {
                        val id = if (form.contains("highlight:42")) "highlight:42" else "123"
                        """{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"$id","items":[$image]}]}}}"""
                    }
                    form.contains("28036671149327607") -> """{"data":{"user":{"pk":"123","username":"sample","is_private":false,"media_count":1,"hd_profile_pic_url_info":{"url":"https://cdn.example/full.jpg","width":1080,"height":1080}}}}"""
                    form.contains("29104886249145907") -> """{"data":{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[],"page_info":{"has_next_page":false}}}}"""
                    else -> throw AssertionError("Unexpected account query")
                })
            }, accountGet = { url, headers ->
                feedCalls++
                assertTrue(headers["Cookie"].orEmpty().contains("SYNTHETIC_TEST_ONLY"))
                reply(Request.Builder().url(url).build(), """{"items":[],"more_available":false}""")
            })
            val profile = api.profileByUsername("sample")
            assertEquals("https://cdn.example/story.jpg", api.activeStories("sample").single().imageUrl)
            assertEquals("42", api.highlights("sample").single().id)
            assertEquals("https://cdn.example/story.jpg", api.highlightMedia("42").single().items.single().imageUrl)
            assertEquals("https://cdn.example/full.jpg", api.avatarMedia(profile).items.single().imageUrl)
            assertTrue(api.profilePostsPage(profile).posts.isEmpty())
            assertEquals("Do not use legacy mobile feed for web session", 0, feedCalls)
            assertEquals(6, requests.size)
        } finally { store.clear() }
    }

    @Test fun publicOptInDoesNotAuthorizeUnfollowedPrivateStories() {
        val store = store()
        try {
            store.save(fixture)
            var webCalls = 0
            val api = SessionApi(store, publicAccountEnabled = { true }, accountWebRequest = { request ->
                webCalls++; reply(request, html(private = true))
            }, accountGet = { url, _ -> reply(Request.Builder().url(url).build(), """{"following":false}""") })
            try { api.activeStories("sample"); fail("Unfollowed private content must be denied") }
            catch (_: AppError.PrivateContent) { }
            assertEquals("No reel query may run before private access was verified", 1, webCalls)
        } finally { store.clear() }
    }

    @Test fun accountGraphqlRefusalPausesAccountAndDoesNotFallBackToGuest() {
        val store = store()
        try {
            store.save(fixture)
            var calls = 0
            val client = PublicInstagramClient(account = store, accountRequest = { request ->
                calls++
                reply(request, if (request.method == "GET") html() else """{"errors":[{"code":1675004}]}""")
            })
            try { client.storyReels("123"); fail() } catch (_: AppError.RateLimited) { }
            try { client.highlightTray("123"); fail() } catch (_: AppError.RateLimited) { }
            try { store.assertRequestsAllowed(); fail() } catch (_: AppError.RateLimited) { }
            assertEquals(2, calls)
        } finally { store.save(fixture); store.clear() }
    }

    @Test fun optInNeverSendsCredentialsToAnUnrelatedHost() {
        val store = store()
        try {
            store.save(fixture)
            var calls = 0
            val client = PublicInstagramClient(web = "https://unrelated.example", account = store,
                accountRequest = { calls++; throw AssertionError("Credential-origin gate was bypassed") })
            try { client.prepare("/"); fail() } catch (_: AppError.InvalidLink) { }
            assertEquals(0, calls)
        } finally { store.clear() }
    }

    @Test fun consentIsOffByDefaultAndBoundToTheApprovedAccountIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val previous = container.settings.publicAccountUserId
        try {
            container.settings.publicAccountUserId = null
            container.session.save(fixture)
            assertFalse(container.publicAccountMode())
            container.settings.publicAccountUserId = "999"
            assertTrue(container.publicAccountMode())
            container.session.save(fixture.copy(userId = "888"))
            assertFalse(container.publicAccountMode())
            container.session.clear()
            assertFalse(container.publicAccountMode())
        } finally { container.settings.publicAccountUserId = previous; container.session.clear() }
    }
    @Test fun browserReadPipelineFeedsSearchTrayProfilesAndPostThumbnailsWithoutNativeReplay() {
        val store = store()
        val previous = store.get()
        val calls = mutableListOf<String>()
        try {
            store.save(fixture)
            val api = SessionApi(store, publicAccountEnabled = { true },
                accountWebRequest = { throw AssertionError("No native cookie replay") },
                accountGraph = { _, name, variables, _ ->
                    org.json.JSONObject(when (name) {
                        "PolarisSearchBoxRefetchableQuery" -> {
                            assertEquals("sample", variables.getJSONObject("data").getString("query"))
                            """{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"sample"}}]}}}"""
                        }
                        "PolarisProfilePageContentQuery" -> """{"data":{"user":{"pk":"123","username":"sample","is_private":false}}}"""
                        "PolarisProfileReelsTabContentQuery_connection" -> {
                            assertEquals("123", variables.getJSONObject("data").getString("target_user_id"))
                            assertEquals(12, variables.getJSONObject("data").getInt("page_size"))
                            assertFalse(variables.has("after"))
                            """{"data":{"xdt_api__v1__clips__user__connection_v2":{"edges":[{"node":{"media":$image}}],"page_info":{"has_next_page":false}}}}"""
                        }
                        "PolarisProfilePostsTabContentQuery_connection" -> """{"data":{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[{"node":$image}],"page_info":{"has_next_page":false}}}}"""
                        else -> throw AssertionError("Unexpected graph: $name")
                    })
                },
                accountRead = { path ->
                    calls += path
                    org.json.JSONObject(when {
                        path == "/api/v1/feed/reels_tray/" -> """{"tray":[{"user":{"pk":"123","username":"sample"},"latest_reel_media":30}]}"""
                        path.startsWith("/api/v1/users/web_profile_info/") -> """{"data":{"user":{"pk":"123","username":"sample","is_private":false}}}"""
                        path.startsWith("/api/v1/feed/user/123/") -> """{"items":[$image],"more_available":false}"""
                        else -> throw AssertionError("Unexpected browser path")
                    })
                }, accountGet = { _, _ -> throw AssertionError("No native discovery replay") })
            assertEquals("sample", api.searchUsers("sample").single().username)
            assertEquals("sample", api.followingStoryTray().single().user.username)
            val profile = api.profileByUsername("sample")
            val page = api.profilePostsPage(profile)
            assertEquals("https://cdn.example/story.jpg", page.posts.single().thumbUrl)
            assertTrue(page.posts.single().previewUrls.isNotEmpty())
            val reels = api.profilePostsPage(profile, reels = true)
            assertTrue(reels.posts.single().permalink.contains("/reel/"))
            assertEquals("https://cdn.example/story.jpg", reels.posts.single().thumbUrl)
            assertEquals(listOf("/api/v1/feed/reels_tray/"), calls)
        } finally { if (previous == null) store.clear() else store.save(previous) }
    }

    @Test fun exactProfileIdentityDoesNotSubstituteSimilarSearchResults() {
        val store = store()
        try {
            store.save(fixture)
            var requests = 0
            val client = PublicInstagramClient(account = store,
                accountRequest = { throw AssertionError("Exact profile lookup must use the declared browser graph") },
                accountGraph = { _, name, variables, _ ->
                    requests++
                    assertEquals("PolarisSearchBoxRefetchableQuery", name)
                    assertEquals("sample", variables.getJSONObject("data").getString("query"))
                    org.json.JSONObject("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"555","username":"sample_fan","is_private":false}}]}}}""")
                })
            try { client.profileMetadata("sample"); fail("A similar username must never replace the exact requested identity") }
            catch (_: AppError.NotFound) { }
            assertEquals(1, requests)
        } finally { store.clear() }
    }

    @Test fun accountPostsAndReelsPageIndependentlyWithTheirOwnCursorsAndMediaTypes() {
        val store = store()
        try {
            store.save(fixture)
            val calls = mutableListOf<String>()
            fun media(code: String, id: String, video: Boolean): org.json.JSONObject =
                org.json.JSONObject().put("id", id).put("pk", id).put("code", code)
                    .put("media_type", if (video) 2 else 1).put("is_video", video)
                    .put("user", org.json.JSONObject().put("pk", "123").put("username", "sample"))
                    .put("display_url", "https://cdn.example/$code.jpg")
                    .put("image_versions2", org.json.JSONObject().put("candidates",
                        org.json.JSONArray().put(org.json.JSONObject().put("url", "https://cdn.example/$code.jpg")
                            .put("width", 720).put("height", 1280))))
                    .apply { if (video) put("video_versions", org.json.JSONArray().put(org.json.JSONObject()
                        .put("url", "https://cdn.example/$code.mp4").put("width", 720).put("height", 1280))) }
            val api = SessionApi(store, publicAccountEnabled = { true }, accountGraph = { _, name, variables, _ ->
                if (name == null) {
                    assertEquals("ReelTwo", variables.getString("shortcode"))
                    org.json.JSONObject().put("data", org.json.JSONObject().put(
                        "xdt_api__v1__media__shortcode__web_info", org.json.JSONObject().put("items",
                            org.json.JSONArray().put(media("ReelTwo", "402", true)))))
                } else if (name == "PolarisSearchBoxRefetchableQuery") {
                    assertEquals("sample", variables.getJSONObject("data").getString("query"))
                    org.json.JSONObject("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"sample","is_private":false}}]}}}""")
                } else {
                val isReels = name == "PolarisProfileReelsTabContentQuery_connection"
                assertTrue("Only independent Posts and Reels connections are expected", isReels ||
                    name == "PolarisProfilePostsTabContentQuery_connection")
                val cursor = variables.optString("after").takeUnless { it.isBlank() || it == "null" }
                calls += "$name:${cursor ?: "first"}"
                val reel = isReels
                if (reel) {
                    assertEquals("123", variables.getJSONObject("data").getString("target_user_id"))
                    assertEquals(12, variables.getJSONObject("data").getInt("page_size"))
                } else {
                    assertEquals("sample", variables.getString("username"))
                    assertEquals(100, variables.getInt("first"))
                }
                val second = cursor != null
                val node = media(if (reel) if (second) "ReelTwo" else "ReelOne"
                    else if (second) "PostTwo" else "PostOne", if (reel) if (second) "402" else "401"
                    else if (second) "302" else "301", reel)
                val edge = if (reel) org.json.JSONObject().put("node", org.json.JSONObject().put("media", node))
                    else org.json.JSONObject().put("node", node)
                val connectionKey = if (reel) "xdt_api__v1__clips__user__connection_v2"
                    else "xdt_api__v1__feed__user_timeline_graphql_connection"
                org.json.JSONObject().put("data", org.json.JSONObject().put(connectionKey,
                    org.json.JSONObject().put("edges", org.json.JSONArray().put(edge))
                        .put("page_info", org.json.JSONObject().put("has_next_page", !second)
                            .put("end_cursor", if (second) "" else if (reel) "reels-page-2" else "posts-page-2"))))
                }
            })
            val profile = SessionApi.Profile("123", "sample", null, null, false, 2)

            val postsFirst = api.profilePostsPage(profile)
            assertEquals("PostOne", postsFirst.posts.single().shortcode)
            assertEquals("posts-page-2", postsFirst.nextCursor)
            val postsSecond = api.profilePostsPage(profile, postsFirst.nextCursor)
            assertEquals("PostTwo", postsSecond.posts.single().shortcode)
            assertNull(postsSecond.nextCursor)
            assertEquals(PostType.POST, postsSecond.posts.single().type)
            assertTrue(postsSecond.posts.single().previewUrls.isNotEmpty())

            val reelsFirst = api.profilePostsPage(profile, reels = true)
            assertEquals("ReelOne", reelsFirst.posts.single().shortcode)
            assertEquals("reels-page-2", reelsFirst.nextCursor)
            val reelsSecond = api.profilePostsPage(profile, reelsFirst.nextCursor, reels = true)
            assertEquals("ReelTwo", reelsSecond.posts.single().shortcode)
            assertNull(reelsSecond.nextCursor)
            val reelSummary = reelsSecond.posts.single()
            assertEquals(PostType.REEL, reelSummary.type)
            assertTrue("Reel page remains a summary until the user selects it", reelSummary.items.isEmpty())
            assertTrue("Reel page should provide preview candidates", reelSummary.previewUrls.isNotEmpty())
            val resolvedReel = api.resolveBrowserPost(reelSummary)
            assertTrue("Selected account Reels path should resolve a video rendition", resolvedReel.items.single().isVideo)
            assertEquals("https://cdn.example/ReelTwo.mp4", resolvedReel.items.single().videoVariants.single().url)
            assertEquals(listOf(
                "PolarisProfilePostsTabContentQuery_connection:first",
                "PolarisProfilePostsTabContentQuery_connection:posts-page-2",
                "PolarisProfileReelsTabContentQuery_connection:first",
                "PolarisProfileReelsTabContentQuery_connection:reels-page-2"), calls)
        } finally { store.clear() }
    }

    @Test fun signedInPostUsesShortcodeWebInfoRatherThanLoggedOutRoot() {
        val store = store()
        val previous = store.get()
        try {
            store.save(fixture)
            val client = PublicInstagramClient(account = store,
                accountRequest = { throw AssertionError("No native replay") },
                accountGraph = { id, name, variables, _ ->
                    assertEquals("27128499623469141", id)
                    assertNull(name)
                    assertEquals("ABC", variables.getString("shortcode"))
                    assertFalse(variables.has("media_id"))
                    assertFalse(variables.getBoolean("__relay_internal__pv__PolarisAIGMMediaWebLabelEnabledrelayprovider"))
                    org.json.JSONObject("""{"data":{"xdt_api__v1__media__shortcode__web_info":{"items":[{"pk":"55","code":"ABC","media_type":1,"user":{"pk":"123","username":"sample"},"image_versions2":{"candidates":[{"url":"https://cdn.example/post.jpg","width":1080,"height":1080}]}}]}}}""")
                })
            val post = client.accountPost("ABC", LinkParser.Parsed.Post.Kind.P)
            assertEquals("https://cdn.example/post.jpg", post.items.single().imageUrl)
            assertEquals("sample", post.ownerUsername)
        } finally { if (previous == null) store.clear() else store.save(previous) }
    }

    @Test fun trayStoryDetailsAndSavesNeverResolveOwnersThroughGuestOrNativeTransport() {
        val store = store()
        val previous = store.get()
        try {
            store.save(fixture)
            val reads = mutableListOf<String>()
            val api = SessionApi(store, publicAccountEnabled = { false },
                accountWebRequest = { throw AssertionError("No native replay") },
                accountGraph = { _, name, variables, _ ->
                    assertEquals("PolarisStoriesV3ReelPageStandaloneQuery", name)
                    assertEquals("123", variables.getJSONArray("reel_ids_arr").getString(0))
                    org.json.JSONObject("""{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"123","user":{"pk":"123","username":"sample"},"items":[$image]}]}}}""")
                }, accountRead = { path ->
                    reads += path
                    org.json.JSONObject(when {
                        path.startsWith("/api/v1/collections/list/") -> """{"items":[{"collection_id":"99","collection_type":"ALL_MEDIA_AUTO_COLLECTION","collection_name":"All posts"},{"collection_id":"42","collection_type":"MEDIA","collection_name":"Travel","collection_media_count":1,"cover_media":{"image_versions2":{"candidates":[{"url":"https://cdn.example/collection.jpg","width":1080,"height":1080}]}}}],"more_available":false}"""
                        path.startsWith("/api/v1/feed/saved/posts/") || path.startsWith("/api/v1/feed/collection/42/posts/") -> """{"items":[{"media":$image}],"more_available":false}"""
                        else -> throw AssertionError("Unexpected read: $path")
                    })
                }, accountGet = { _, _ -> throw AssertionError("No native read") })
            assertEquals("55", api.followedStories("123", "sample").single().mediaId)
            val folders = api.savedCollections()
            assertEquals(listOf("all", "42"), folders.map { it.id })
            assertEquals("https://cdn.example/collection.jpg", folders.last().cover)
            assertEquals(1, api.collectionPosts("all").size)
            assertEquals(1, api.collectionPosts("42").size)
            assertEquals(3, reads.size)
        } finally { if (previous == null) store.clear() else store.save(previous) }
    }

    @Test fun homeEntryAndCacheReadsNeverWaitForBrowserNetworkLock() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = com.aumakua.app.engine.HomeStories(context, preferenceName = "home-cache-test")
        val store = store()
        val previous = store.get()
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            store.save(fixture)
            val api = SessionApi(store, accountRead = {
                started.countDown()
                assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                org.json.JSONObject("""{"tray":[]}""")
            })
            val loading = executor.submit { cache.refresh("123", api, force = true) }
            assertTrue(started.await(2, java.util.concurrent.TimeUnit.SECONDS))
            executor.submit { cache.onEntry(); cache.cached("123"); cache.due("123") }
                .get(1, java.util.concurrent.TimeUnit.SECONDS)
            release.countDown()
            loading.get(3, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            release.countDown(); executor.shutdownNow()
            context.getSharedPreferences("home-cache-test", android.content.Context.MODE_PRIVATE).edit().clear().commit()
            if (previous == null) store.clear() else store.save(previous)
        }
    }

}
