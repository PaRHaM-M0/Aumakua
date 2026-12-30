package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import com.aumakua.app.ui.components.*
import com.aumakua.app.ui.preview.DetailsContent
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreviewDetailsLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun detailActionsStayInOneScrollableRowAtNarrowWidthAndLargeFont() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val post = ThumbnailMedia.from(ExternalMedia("55", "Fixture", "very.long.account.name", "https://invalid.example/thumb.jpg",
            emptyList(), false), "https://www.instagram.com/p/fixture/")!!.copy(caption = "Caption fixture", ownerUsername = "very.long.account.name", ownerUrl = "https://www.instagram.com/very.long.account.name/", collaborators = listOf("collab.account"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Box(Modifier.width(220.dp)) {
                        DetailsContent(post, container.settings, java.util.Locale.US, {}, {}, extraActions = { modifier ->
                            ThumbnailDownloadButton(container, post, modifier)
                        })
                    }
                }
            } } }
            compose.waitUntil(10000) { runCatching { compose.onAllNodesWithTag("download-thumbnail").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            val actionTags = listOf("details-account-action", "details-open-action", "download-thumbnail")
            val bounds = actionTags.map { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
            compose.onNodeWithTag("details-account-action").assertTextContains("Username")
            compose.onNodeWithTag("details-open-action").assertTextContains("Open Instagram")
            compose.onNodeWithTag("download-thumbnail").assertTextContains("Thumbnail")
            compose.onNodeWithTag("details-collaborators").assertTextEquals("Collaborators: @collab.account")
            val copy = compose.onNodeWithTag("details-copy-caption").fetchSemanticsNode().boundsInRoot
            assertTrue(copy.width > 0f && copy.height > 0f)
            assertTrue(bounds.all { it.width > 0 && it.height > 0 })
            assertTrue("Every action must share one row", bounds.all { kotlin.math.abs(it.top - bounds[0].top) < 1f })
            val parent = compose.onNodeWithTag("details-action-container").fetchSemanticsNode().boundsInRoot
            assertTrue("Action row must be narrower than its contents at this test width",
                bounds.last().right > parent.right)
            val firstLeft = bounds.first().left
            compose.onNodeWithTag("details-action-container").performTouchInput { swipeLeft() }
            compose.waitForIdle()
            val scrolledFirstLeft = compose.onNodeWithTag("details-account-action").fetchSemanticsNode().boundsInRoot.left
            assertTrue("Narrow action row should scroll horizontally", scrolledFirstLeft < firstLeft)
        }
    }
    @Test fun completedBorderFadesAfterFiveSecondsButActiveBorderRemains() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.mainClock.autoAdvance = false
            val active = mutableStateOf(false)
            scenario.onActivity { it.setContent { MaterialTheme {
                val alpha by downloadBorderAlpha(active.value, true, "fixture")
                Text(if (alpha > .01f) "visible" else "hidden", Modifier.testTag("border-state"))
            } } }
            fun visible() = runCatching { compose.onNodeWithTag("border-state").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text == "visible" }.getOrDefault(false)
            compose.mainClock.advanceTimeBy(500)
            compose.waitUntil(5000) { visible() }
            val began = android.os.SystemClock.elapsedRealtime()
            compose.waitUntil(5000) { android.os.SystemClock.elapsedRealtime() - began >= 4000 }
            try { compose.onNodeWithTag("border-state").assertTextEquals("visible") }
            catch (_: AssertionError) { throw AssertionError("code=completion-border-disappeared-early") }
            compose.waitUntil(3000) {
                compose.mainClock.advanceTimeBy(100)
                !visible()
            }
            compose.onNodeWithTag("border-state").assertTextEquals("hidden")
            compose.runOnIdle { active.value = true }
            compose.mainClock.advanceTimeBy(500)
            compose.waitUntil(3000) { visible() }
            val activeBegan = android.os.SystemClock.elapsedRealtime()
            compose.waitUntil(6500) { android.os.SystemClock.elapsedRealtime() - activeBegan >= 5500 }
            try { compose.onNodeWithTag("border-state").assertTextEquals("visible") }
            catch (_: AssertionError) { throw AssertionError("code=active-border-disappeared") }
        }
    }
}
