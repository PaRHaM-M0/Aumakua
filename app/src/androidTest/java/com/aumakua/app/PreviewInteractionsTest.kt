package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.engine.*
import com.aumakua.app.ui.components.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreviewInteractionsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun capsuleTapSelectsWholeUrlAgainAfterEditingAcrossServices() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for ((label, url) in listOf("Pinterest" to "https://www.pinterest.com/Parhamofficial/cool-crafts/",
                "Instagram" to "https://www.instagram.com/sample/", "YouTube" to "https://youtu.be/8vpN5ILAK0Q")) {
                scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                    SearchTitle(label, url, {})
                } } }
                val editor = compose.onNodeWithTag("page-search")
                editor.performTouchInput { click() }
                compose.waitForIdle()
                editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, url.length)))
                editor.performTextReplacement("replacement")
                editor.performTouchInput { click() }
                compose.waitForIdle()
                editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, 11)))
            }
        }
    }

    @Test fun thumbnailActionQueuesOnlyThePhotoAndStaysDisabledDuringRecomposition() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val held = kotlinx.coroutines.CompletableDeferred<Unit>()
        val tick = mutableStateOf(0)
        val queued = mutableListOf<PostInfo>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                val media = ExternalMedia("video", "Fixture", "sample", "https://invalid.example/thumb.jpg", emptyList(), true,
                    directUrl = "https://invalid.example/video.mp4")
                ThumbnailDownloadButton(container, ThumbnailMedia.from(media, "https://www.youtube.com/watch?v=abcdefghijk")!!
                    .copy(receivedAt = tick.value.toLong())) { post -> queued.add(post); held.await() }
            } } }
            compose.onNodeWithTag("download-thumbnail").performClick()
            compose.onNodeWithTag("download-thumbnail").assertIsNotEnabled()
            compose.runOnIdle { tick.value++ }
            compose.onNodeWithTag("download-thumbnail").assertIsNotEnabled()
            compose.runOnIdle {
                assertEquals(1, queued.size)
                assertFalse(queued.single().items.single().isVideo)
                assertEquals("https://invalid.example/thumb.jpg", queued.single().items.single().imageUrl)
                assertTrue(queued.single().items.single().videoVariants.isEmpty())
                held.complete(Unit)
            }
            compose.onNodeWithTag("download-thumbnail").assertIsEnabled()
        }
    }

    @Test fun gridHasThreeSquareColumnsAndPreservesOpenAndSelection() {
        val post = ThumbnailMedia.from(ExternalMedia("1", "Fixture", "sample", "https://invalid.example/fixture.jpg", emptyList(), false),
            "https://www.instagram.com/p/fixture/")!!
        var opened = 0
        var toggled = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                var selected by remember { mutableStateOf(false) }
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.width(300.dp).height(300.dp)) {
                    items(6) { index -> PostGridTile(post.copy(mediaId = "$index"), selected,
                        { opened++ }, { selected = !selected; toggled++ }) }
                }
            } } }
            val tiles = compose.onAllNodesWithTag("profile-post-tile")
            tiles.assertCountEquals(6)
            val a = tiles[0].fetchSemanticsNode().boundsInRoot
            val b = tiles[1].fetchSemanticsNode().boundsInRoot
            val c = tiles[2].fetchSemanticsNode().boundsInRoot
            val d = tiles[3].fetchSemanticsNode().boundsInRoot
            assertEquals(a.width, a.height, 1f)
            assertEquals(a.top, b.top, 1f)
            assertEquals(b.top, c.top, 1f)
            assertTrue(d.top >= a.bottom - 1)
            tiles[0].performClick()
            compose.onAllNodesWithTag("profile-post-select", useUnmergedTree = true)[0].performClick()
            compose.runOnIdle { assertEquals(1, opened); assertEquals(1, toggled) }
            tiles[1].performTouchInput { longClick(center) }
            compose.runOnIdle { assertEquals(2, toggled) }
        }
    }
}
