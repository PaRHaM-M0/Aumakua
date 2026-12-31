package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.browser.BrowserRetainedState
import com.aumakua.app.ui.browser.BrowserScreen
import com.aumakua.app.ui.preview.PreviewViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Actual application entry points, not merely the provider helper that beta21 tested. */
@RunWith(AndroidJUnit4::class)
class PublicCollectionsUiLiveTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun requireLive() = assumeTrue(InstrumentationRegistry.getArguments().getString("liveAnonymous") == "true")

    @Test fun newlyReportedNazaninListsExactStoryAndSharedHighlightAndTransfersImage() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveReported") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse(container.session.isLoggedIn())
        val provider = com.aumakua.app.engine.StoryNavigation()
        val profile = provider.profile("nazanin.aygani")
        assertEquals("1136775254", profile.id)
        assertTrue(profile.privacyKnown && !profile.isPrivate)
        val stories = container.sessionApi.activeStories("nazanin.aygani")
        assertTrue(stories.any { it.mediaId == "4052080003335373681" })
        assertTrue(container.sessionApi.highlights("nazanin.aygani").any { it.id == "18045354923250558" })
        val collection = provider.highlightForUser("nazanin.aygani", "18045354923250558")
        assertTrue(collection.isNotEmpty())
        lateinit var highlightModel: PreviewViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            highlightModel = PreviewViewModel(container, "https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDQ1MzU0OTIzMjUwNTU4?story_media_id=3570833841587609056_1136775254&bqrl=NzA0dTI3dGhqdGgx")
            highlightModel.load()
        }
        val shared = runBlocking { withTimeout(120_000) { highlightModel.state.first { it !is PreviewViewModel.State.Loading } } }
        assertTrue("Exact shared highlight must open through the app preview", shared is PreviewViewModel.State.Loaded)
        val sharedPost = (shared as PreviewViewModel.State.Loaded).post
        assertTrue(sharedPost.permalink.contains("18045354923250558"))
        assertTrue(sharedPost.items.isNotEmpty())
        assertFalse("Requested shared item cannot silently disappear", shared.requestedItemUnavailable)
        val sharedItem = sharedPost.items.single { it.mediaId?.substringBefore('_') == "3570833841587609056" }
        val sharedFile = java.io.File.createTempFile("nazanin-shared-", if (sharedItem.isVideo) ".mp4" else ".jpg", context.cacheDir)
        try {
            val url = if (sharedItem.isVideo) sharedItem.videoVariants.first().url else sharedItem.imageUrl!!
            com.aumakua.app.engine.ResumableFile.download(com.aumakua.app.engine.Http.client.newBuilder()
                .followRedirects(false).followSslRedirects(false).build(), url, sharedFile,
                headers = mapOf("Referer" to "https://www.instagram.com/"),
                acceptContentType = { it?.startsWith(if (sharedItem.isVideo) "video/" else "image/") == true },
                progress = { done, _ -> assertTrue(done <= 30_000_000) })
            assertTrue(sharedFile.length() > 0)
            if (sharedItem.isVideo) {
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(sharedFile.path)
                    assertTrue((0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString("mime").orEmpty().startsWith("video/") })
                } finally { extractor.release() }
            } else {
                val bitmap = android.graphics.BitmapFactory.decodeFile(sharedFile.path)
                assertNotNull(bitmap)
                bitmap.recycle()
            }
            val downloader = com.aumakua.app.engine.MediaDownloader(context)
            val (uri, output) = downloader.openOutput("nazanin-shared-${java.util.UUID.randomUUID()}.${if (sharedItem.isVideo) "mp4" else "jpg"}",
                if (sharedItem.isVideo) "video/mp4" else "image/jpeg", "nazanin.aygani")
            try {
                output.use { target -> sharedFile.inputStream().use { it.copyTo(target) } }
                downloader.commit(uri)
                fun digest(input: java.io.InputStream): ByteArray = input.use { stream ->
                    val hash = java.security.MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(65536)
                    while (true) { val n = stream.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) }
                    hash.digest()
                }
                assertArrayEquals(digest(sharedFile.inputStream()), digest(context.contentResolver.openInputStream(uri)!!))
            } finally { downloader.discard(uri) }
        } finally { sharedFile.delete() }
        lateinit var model: PreviewViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model = PreviewViewModel(container, "https://www.instagram.com/stories/nazanin.aygani/4052080003335373681?utm_source=ig_story_item_share&lqvp=MXZkZ3A4Z3BtOWYwYw==")
            model.load()
        }
        val result = runBlocking { withTimeout(120_000) { model.state.first { it !is PreviewViewModel.State.Loading } } }
        assertTrue("Exact story failed: ${(result as? PreviewViewModel.State.Failed)?.error?.messageKey}", result is PreviewViewModel.State.Loaded)
        val post = (result as PreviewViewModel.State.Loaded).post
        assertEquals("4052080003335373681", post.mediaId?.substringBefore('_'))
        val item = post.items.single()
        val file = java.io.File.createTempFile("nazanin-exact-", ".jpg", context.cacheDir)
        try {
            assertFalse(item.isVideo)
            com.aumakua.app.engine.ResumableFile.download(com.aumakua.app.engine.Http.client.newBuilder()
                .followRedirects(false).followSslRedirects(false).build(), item.imageUrl!!, file,
                headers = mapOf("Referer" to "https://www.instagram.com/"),
                acceptContentType = { it?.startsWith("image/") == true },
                progress = { done, _ -> assertTrue(done <= 30_000_000) })
            val bitmap = android.graphics.BitmapFactory.decodeFile(file.path)
            assertNotNull("Exact story image must decode on Android", bitmap)
            bitmap.recycle()
        } finally { file.delete() }
    }

    @Test fun profileButtonsFetchStoriesThenHighlightsThenOpenCollectionWithoutLogin() {
        requireLive()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (android.os.Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse("Anonymous UI gate requires logged-out install", container.session.isLoggedIn())
        val loginCalls = AtomicInteger()
        lateinit var retained: BrowserRetainedState
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                val state: BrowserRetainedState = viewModel()
                SideEffect { retained = state }
                // No usable Instagram profile metadata: public category buttons must still work.
                state.initialized = true
                            state.loadedUsername = "realrudyreyes"
                state.viewerId = container.session.userId()
                BrowserScreen(container, "realrudyreyes", {}, { loginCalls.incrementAndGet() }, {}, {}, {})
            } } }
            compose.waitUntil(30_000) { runCatching { compose.onAllNodesWithTag("profile-category-stories").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            compose.onNodeWithTag("profile-category-stories").performClick()
            compose.waitUntil(120_000) { retained.fetchGeneration > 0 && !retained.busy }
            compose.runOnIdle {
                assertEquals("Public stories opened login", 0, loginCalls.get())
                assertNull("Stories fetch failed: ${retained.error?.messageKey}", retained.error)
                assertTrue("Profile stories empty", retained.posts.isNotEmpty())
            }
            compose.onNodeWithTag("profile-category-highlights").performClick()
            compose.waitUntil(120_000) { retained.tab == "highlights" && !retained.busy }
            compose.runOnIdle {
                assertEquals("Public highlights opened login", 0, loginCalls.get())
                assertNull("Highlights fetch failed: ${retained.error?.messageKey}", retained.error)
                assertTrue("Profile highlights empty", retained.highlights.isNotEmpty())
            }
            compose.onNodeWithTag("profile-post-grid").performScrollToNode(hasTestTag("profile-highlight-tile"))
            compose.onAllNodesWithTag("profile-highlight-tile").onFirst().performClick()
            compose.waitUntil(120_000) { retained.tab == "highlight" && !retained.busy }
            compose.runOnIdle {
                assertEquals(0, loginCalls.get())
                assertNull("Collection fetch failed: ${retained.error?.messageKey}", retained.error)
                assertTrue("Opened highlight empty", retained.posts.isNotEmpty())
            }
        }
    }

    @Test fun reportedSharedHighlightTransfersAllItemsThroughPreviewAndMediaStore() {
        requireLive()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse(container.session.isLoggedIn())
        lateinit var model: PreviewViewModel
        instrumentation.runOnMainSync {
            model = PreviewViewModel(container, "https://www.instagram.com/s/aGlnaGxpZ2h0OjE3OTI0MDMzMTAwMTgyOTQ4?story_media_id=3970819258341071671_1428711664&gwpx=MThidXAybTlmZ2xmNw==")
            model.load()
        }
        val result = runBlocking { withTimeout(120_000) { model.state.first { it !is PreviewViewModel.State.Loading } } }
        assertTrue("Reported exact highlight failed: ${(result as? PreviewViewModel.State.Failed)?.error?.messageKey}", result is PreviewViewModel.State.Loaded)
        val post = (result as PreviewViewModel.State.Loaded).post
        assertEquals("Reported highlight snapshot incomplete", 28, post.items.size)
        assertTrue(post.permalink.contains("17924033100182948"))
        assertFalse("Original requested media ID must be identified, not silently substituted", result.requestedItemUnavailable)
        assertEquals(1, post.items.count { it.mediaId?.substringBefore('_') == "3970819258341071671" })
        val directory = java.io.File(context.cacheDir, "reported-highlight-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val downloader = com.aumakua.app.engine.MediaDownloader(context)
        val client = com.aumakua.app.engine.Http.client.newBuilder().followRedirects(false).followSslRedirects(false)
            .addInterceptor { chain ->
                assertNull("No account cookies on CDN requests", chain.request().header("Cookie"))
                chain.proceed(chain.request())
            }.build()
        fun digest(input: java.io.InputStream): ByteArray = input.use { stream ->
            val hash = java.security.MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            while (true) { val n = stream.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) }
            hash.digest()
        }
        try {
            post.items.forEachIndexed { index, item ->
                val url = if (item.isVideo) item.videoVariants.single().url else item.imageUrl!!
                val extension = if (item.isVideo) "mp4" else "jpg"
                val mime = if (item.isVideo) "video/mp4" else "image/jpeg"
                val target = java.io.File(directory, "$index.$extension")
                com.aumakua.app.engine.ResumableFile.download(client, url, target,
                    headers = mapOf("Referer" to "https://www.instagram.com/"),
                    acceptContentType = { it?.startsWith(if (item.isVideo) "video/" else "image/") == true },
                    progress = { done, _ -> assertTrue("Bounded at 30MB per item", done <= 30_000_000) })
                assertTrue(target.length() > 0)
                if (item.isVideo) {
                    val extractor = android.media.MediaExtractor()
                    try {
                        extractor.setDataSource(target.path)
                        assertTrue((0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString("mime").orEmpty().startsWith("video/") })
                    } finally { extractor.release() }
                } else {
                    val bitmap = android.graphics.BitmapFactory.decodeFile(target.path)
                    assertNotNull("Downloaded image does not decode", bitmap)
                    assertTrue(bitmap.width > 0 && bitmap.height > 0)
                    bitmap.recycle()
                }
                val (uri, output) = downloader.openOutput("reported-highlight-${java.util.UUID.randomUUID()}.$extension", mime, post.ownerUsername)
                try {
                    output.use { out -> target.inputStream().use { it.copyTo(out) } }
                    downloader.commit(uri)
                    assertArrayEquals(digest(target.inputStream()), digest(context.contentResolver.openInputStream(uri)!!))
                } finally { downloader.discard(uri) }
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun reportedExactNealsoltaniStoryLoadsWithoutSubstitutionAndTransfersMedia() {
        requireLive()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val container = (context.applicationContext as AumakuaApp).container
        assertFalse(container.session.isLoggedIn())
        lateinit var model: PreviewViewModel
        instrumentation.runOnMainSync {
            model = PreviewViewModel(container, "https://www.instagram.com/stories/nealsoltani/4051165640632907614?utm_source=ig_story_item_share&fqnt=czNiZXdqbHMyN3Y1")
            model.load()
        }
        val result = runBlocking { withTimeout(120_000) { model.state.first { it !is PreviewViewModel.State.Loading } } }
        assertTrue("Exact reported story must load, not another current story: ${(result as? PreviewViewModel.State.Failed)?.error?.messageKey}", result is PreviewViewModel.State.Loaded)
        val post = (result as PreviewViewModel.State.Loaded).post
        assertEquals("nealsoltani", post.ownerUsername)
        assertEquals("4051165640632907614", post.mediaId?.substringBefore('_'))
        assertEquals(1, post.items.size)
        val item = post.items.single()
        val url = if (item.isVideo) item.videoVariants.first().url else item.imageUrl!!
        val file = java.io.File.createTempFile("reported-exact-story-", if (item.isVideo) ".mp4" else ".jpg", context.cacheDir)
        try {
            com.aumakua.app.engine.ResumableFile.download(com.aumakua.app.engine.Http.client.newBuilder()
                .followRedirects(false).followSslRedirects(false).build(), url, file,
                headers = mapOf("Referer" to "https://www.instagram.com/"),
                acceptContentType = { it?.startsWith(if (item.isVideo) "video/" else "image/") == true },
                progress = { done, _ -> assertTrue(done <= 30_000_000) })
            assertTrue(file.length() > 0)
            if (item.isVideo) {
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(file.path)
                    assertTrue((0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString("mime").orEmpty().startsWith("video/") })
                } finally { extractor.release() }
            } else {
                val bitmap = android.graphics.BitmapFactory.decodeFile(file.path)
                assertNotNull(bitmap)
                bitmap.recycle()
            }
        } finally { file.delete() }
    }

    @Test fun directHighlightPreviewDoesNotStopAtLoginGate() {
        requireLive()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val container = (instrumentation.targetContext.applicationContext as AumakuaApp).container
        assertFalse(container.session.isLoggedIn())
        val highlight = container.sessionApi.highlights("realrudyreyes").first()
        lateinit var model: PreviewViewModel
        instrumentation.runOnMainSync {
            model = PreviewViewModel(container, "https://www.instagram.com/stories/highlights/${highlight.id}/")
            model.load()
        }
        val result = runBlocking { withTimeout(120_000) { model.state.first { it !is PreviewViewModel.State.Loading } } }
        assertTrue("Highlight preview failed: ${(result as? PreviewViewModel.State.Failed)?.error?.messageKey}", result is PreviewViewModel.State.Loaded)
        assertTrue((result as PreviewViewModel.State.Loaded).post.items.isNotEmpty())
    }
}
