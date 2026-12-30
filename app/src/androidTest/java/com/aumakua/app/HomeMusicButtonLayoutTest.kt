package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.home.HomeMusicModeButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeMusicButtonLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun circularMusicControlKeepsFortyEightDpTouchTargetInNarrowRtlLargeText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var toggled = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.5f),
                ) {
                    Box(Modifier.width(280.dp)) {
                        HomeMusicModeButton(musicMode = toggled, onToggle = { toggled = !toggled })
                    }
                }
            } } }

            compose.onNodeWithTag("home-music-surface").assertExists()
            compose.onNodeWithTag("home-music").assertExists().performClick()
            val bounds = compose.onNodeWithTag("home-music-surface").fetchSemanticsNode().boundsInRoot
            val density = context.resources.displayMetrics.density
            assertEquals("Music control must remain circular-sized at the narrow breakpoint",
                48f * density, bounds.width, 1f)
            assertEquals("Music control keeps a square touch surface",
                bounds.width, bounds.height, 1f)
            compose.runOnIdle { assertTrue("Music mode should toggle from the circular affordance", toggled) }
        }
    }
}
