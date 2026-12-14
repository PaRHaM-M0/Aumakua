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
