package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.*
import com.aumakua.app.ui.preview.LoadedContent
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreviewCompactSpacingTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun twelveSlideGridMeasuresItsActualTilesAndEngagementImmediatelyFollows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val post = PostInfo("compact-grid", "Fixture", "https://www.instagram.com/p/Fixture/", PostType.POST,
            "Caption", null, 1, "fixture", "https://www.instagram.com/fixture/", 4353, 3929, null, null,
            emptyList(), emptyList(), (1..12).map { MediaItem(it, false, null, emptyList(), "$it") }, null)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                Box(Modifier.width(360.dp).fillMaxHeight()) {
                    LoadedContent(post = post, initialItem = null, requestedItemUnavailable = false, container = container,
                        selectionMode = false, selected = emptySet(), zipMode = true, showDetails = true,
                        onSelectAll = {}, onClearSelection = {}, onLongPress = {}, onTap = {}, onToggleZip = {},
                        onToggleDetails = {}, onCopyCaption = {}, onOpenUrl = {}, onOpenProfile = {}, onDownload = {})
                }
            } } }
            compose.waitForIdle()
            val grid = compose.onNodeWithTag("preview-media-grid-container").fetchSemanticsNode().boundsInRoot
            val density = context.resources.displayMetrics.density
            val side = (grid.width - 12 * density) / 3
            assertEquals("No fixed 130dp row or empty tail", side * 4 + 18 * density, grid.height, 2f)
            val row = compose.onNodeWithTag("post-engagement-row").fetchSemanticsNode().boundsInRoot
            assertTrue("Stats/details must follow grid without large blank area", row.top - grid.bottom <= 14 * density)
            compose.onNodeWithTag("preview-instagram-owner").assertExists()
        }
    }
}
