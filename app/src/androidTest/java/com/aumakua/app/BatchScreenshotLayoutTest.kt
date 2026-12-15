package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.batch.BatchPostTile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchScreenshotLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun onePostPerTileThreeColumnsAndIndependentOpenSelectThumbnail() {
        var opened = 0
        var toggled = 0
        var thumbnails = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.width(360.dp).height(500.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items((1..6).toList()) { ordinal ->
                        BatchPostTile(null, "page$ordinal", ordinal, ordinal == 1, ordinal == 2, false,
                            { toggled++ }, { opened++ }) {
                            TextButton({ thumbnails++ }, Modifier.testTag("fixture-thumbnail")) { Text("Thumbnail") }
                        }
                    }
                }
            } } }
            compose.waitForIdle()
            val bounds = compose.onAllNodesWithTag("batch-post-tile").fetchSemanticsNodes().map { it.boundsInRoot }
            assertEquals(6, bounds.size)
            assertEquals(bounds[0].top, bounds[1].top, 1f)
            assertEquals(bounds[1].top, bounds[2].top, 1f)
            assertTrue(bounds[3].top >= bounds[0].bottom)
            compose.onNodeWithContentDescription("Carousel", useUnmergedTree = true).assertExists()
            compose.onAllNodesWithTag("batch-post-owner", useUnmergedTree = true)[0].assertTextEquals("@page1")
            compose.onAllNodesWithTag("batch-post-ordinal", useUnmergedTree = true)[0].assertTextEquals("1")
            compose.onAllNodesWithTag("batch-post-select", useUnmergedTree = true)[0].performClick()
            compose.onAllNodesWithTag("fixture-thumbnail")[0].performClick()
            compose.runOnIdle { assertEquals(1, toggled); assertEquals(1, thumbnails); assertEquals(0, opened) }
            compose.onAllNodesWithTag("batch-post-tile")[1].performClick()
            compose.runOnIdle { assertEquals(1, opened); assertEquals(1, toggled); assertEquals(1, thumbnails) }
        }
    }
}
