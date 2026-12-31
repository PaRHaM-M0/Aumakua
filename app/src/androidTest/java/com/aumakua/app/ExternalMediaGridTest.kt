package com.aumakua.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.engine.ExternalMedia
import com.aumakua.app.ui.preview.ExternalMediaGridTile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Offline layout/interaction proof only; does not claim live extraction or quality. */
@RunWith(AndroidJUnit4::class)
class ExternalMediaGridTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun compactTilesHaveThreeColumnsAndIndependentSelectionAndDetail() {
        var opened: String? = null
        var selected = setOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity { activity -> activity.setContent {
            var selection by remember { mutableStateOf(emptySet<String>()) }
            MaterialTheme {
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.width(360.dp).height(500.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items((1..6).toList()) { index ->
                        val item = ExternalMedia("$index", "Pin $index", "owner", null, emptyList(), false, isVideo = false)
                        ExternalMediaGridTile(item, item.id in selection, {
                            selection = if (item.id in selection) selection - item.id else selection + item.id
                            selected = selection
                        }, { opened = item.id })
                    }
                }
            }
        }
        }
        compose.waitForIdle()
        val tiles = compose.onAllNodesWithTag("external-media-tile").fetchSemanticsNodes()
        assertEquals(6, tiles.size)
        val bounds = tiles.map { it.boundsInRoot }
        assertEquals(bounds[0].top, bounds[1].top, 1f)
        assertEquals(bounds[1].top, bounds[2].top, 1f)
        assertTrue(bounds[0].right <= bounds[1].left)
        assertTrue(bounds[1].right <= bounds[2].left)
        assertTrue(bounds[3].top >= bounds[0].bottom)
        compose.onAllNodesWithTag("external-media-select", useUnmergedTree = true)[0].performClick()
        compose.runOnIdle { assertEquals(setOf("1"), selected); assertNull(opened) }
        compose.onAllNodesWithTag("external-media-tile")[1].performClick()
        compose.runOnIdle { assertEquals("2", opened); assertEquals(setOf("1"), selected) }
        }
    }
}
