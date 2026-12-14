package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import com.aumakua.app.ui.browser.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose disposal/back-stack restoration with a preloaded offline profile. */
@RunWith(AndroidJUnit4::class)
class BrowserRetentionTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun returningFromPostAndDownloadsKeepsLoadedProfileAndCursor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // This test runs before DeviceSmokeTest on a clean API33 install.
        // An OS notification permission dialog can hide the entire Compose tree;
        // navigation retention must not depend on another test granting it first.
        if (android.os.Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation()
            .uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val container = (context.applicationContext as AumakuaApp).container
        compose.mainClock.autoAdvance = true
        lateinit var initial: BrowserRetainedState
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "profile") {
                    composable("profile") {
                        val retained: BrowserRetainedState = viewModel()
                        SideEffect { initial = retained }
                        if (!retained.initialized) {
                            retained.initialized = true
                            retained.loadedUsername = "fixture"
                            retained.viewerId = container.session.userId()
                            retained.profile = SessionApi.Profile("123", "fixture", "Offline profile", null, false, 1)
                            retained.posts = listOf(ThumbnailMedia.from(ExternalMedia("55", "Fixture", "fixture",
                                "https://invalid.example/thumb.jpg", emptyList(), false), "https://www.instagram.com/p/fixture/")!!
                                .copy(thumbUrl = null, items = emptyList()))
                            retained.nextPostsCursor = "next-page"
                            retained.tab = "posts"
                            retained.selected = setOf(0)
                        }
                        BrowserScreen(container, "fixture", {}, {}, { nav.navigate("post") }, {}, { nav.navigate("downloads") })
                    }
                    composable("post") {
                        Column {
                            Button({ nav.popBackStack() }, Modifier.testTag("post-back")) { Text("Back") }
                            Button({ nav.navigate("downloads") }, Modifier.testTag("post-downloads")) { Text("Downloads") }
                        }
                    }
                    composable("downloads") {
                        Button({ nav.popBackStack() }, Modifier.testTag("downloads-back")) { Text("Back") }
                    }
                }
            } } }
            compose.waitUntil(30_000) {
                runCatching { compose.onAllNodesWithTag("profile-post-grid", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
            }
            val star = compose.onNodeWithTag("profile-favorite").fetchSemanticsNode().boundsInRoot
            val avatar = compose.onNodeWithTag("profile-avatar", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            // Material's 40dp semantic icon button is centered in its 48dp
            // minimum touch target, so its visual top has a normal 4dp inset.
            assertTrue("Favorite star must be at the physical upper right: star=$star avatar=$avatar", star.left > avatar.right && star.center.y < avatar.center.y && star.bottom < avatar.bottom)
            compose.onNodeWithTag("profile-post-grid").performScrollToNode(hasTestTag("profile-post-tile"))
            compose.onNodeWithTag("profile-post-tile").performClick()
            compose.onNodeWithTag("post-downloads").performClick()
            compose.onNodeWithTag("downloads-back").performClick()
            compose.onNodeWithTag("post-back").performClick()
            compose.onNodeWithTag("profile-post-tile").assertExists()
            compose.runOnIdle {
                assertEquals("123", initial.profile?.id)
                assertEquals(1, initial.posts.size)
                assertEquals("next-page", initial.nextPostsCursor)
                assertEquals(setOf(0), initial.selected)
                assertEquals("No reload on return", 0, initial.fetchGeneration)
            }
        }
    }
}
