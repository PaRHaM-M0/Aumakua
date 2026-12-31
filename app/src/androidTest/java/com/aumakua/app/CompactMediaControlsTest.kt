package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.components.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompactMediaControlsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun fourActionsShareOneRowWithoutOverlapAtNarrowWidthsAndLargeFonts() {
        val calls = mutableListOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (width in listOf(280, 360)) for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                    CompositionLocalProvider(LocalLayoutDirection provides direction,
                        LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                        Box(Modifier.width(width.dp)) {
                            MediaDownloadActions({ calls.add("zip") }, { calls.add("files") },
                                { calls.add("all") }, { calls.add("clear") }, true)
                        }
                    }
                } } }
                val nodes = listOf("media-download-start", "selection-all", "selection-clear")
                    .map { compose.onNodeWithTag(it) }
                val bounds = nodes.map { it.fetchSemanticsNode().boundsInRoot }
                val row = compose.onNodeWithTag("media-download-actions").fetchSemanticsNode().boundsInRoot
                bounds.forEach { assertTrue(it.width > 0); assertEquals(row.center.y, it.center.y, 1f) }
                bounds.zipWithNext().forEach { (a, b) -> assertTrue("Actions overlap", a.right <= b.left + 1) }
                assertTrue(bounds.last().right <= row.right + 1)
                if (width == 360 && direction == LayoutDirection.Ltr) screenshot("media-actions")
                compose.onNodeWithTag("download-mode-zip").performClick()
                nodes[0].performClick()
                compose.onNodeWithTag("download-mode-files").performClick()
                nodes[0].performClick()
                nodes.drop(1).forEach { it.performClick() }
            }
            compose.runOnIdle { assertEquals(List(4) { listOf("zip", "files", "all", "clear") }.flatten(), calls) }
        }
    }

    @Test fun avatarImageDoesNotDismissButOutsideTapDoes() {
        var closes = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                var open by remember { mutableStateOf(true) }
                if (open) AvatarPreviewDialog(null, { closes++; open = false }, {}, true)
            } } }
            compose.onNodeWithTag("avatar-dialog-image", useUnmergedTree = true).performTouchInput { click(center) }
            compose.onNodeWithTag("avatar-dialog").assertExists()
            compose.onNodeWithTag("avatar-backdrop").performTouchInput { click(androidx.compose.ui.geometry.Offset(1f, 1f)) }
            compose.onNodeWithTag("avatar-dialog").assertDoesNotExist()
            compose.runOnIdle { assertEquals(1, closes) }
        }
    }

    @Test fun avatarHasOnlyDownloadAndCloseAndMinimalImageInsets() {
        var downloads = 0
        var closes = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                var open by remember { mutableStateOf(true) }
                if (open) AvatarPreviewDialog(null, { closes++; open = false }, { downloads++ }, true)
            } } }
            val dialog = compose.onNodeWithTag("avatar-dialog").fetchSemanticsNode().boundsInRoot
            val image = compose.onNodeWithTag("avatar-dialog-image", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val download = compose.onNodeWithTag("avatar-dialog-download").fetchSemanticsNode().boundsInRoot
            val close = compose.onNodeWithTag("avatar-dialog-close").fetchSemanticsNode().boundsInRoot
            assertEquals(dialog.center.x, image.center.x, 1f)
            assertEquals(image.center.x, download.center.x, 1f)
            assertEquals(download.center.y, close.center.y, 1f)
            assertTrue(download.right <= close.left)
            val density = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            assertTrue(image.left - dialog.left <= 7 * density)
            compose.onNodeWithText("Profile picture").assertDoesNotExist()
            screenshot("avatar")
            compose.onNodeWithTag("avatar-dialog-download").performClick()
            compose.onNodeWithTag("avatar-dialog").assertExists()
            compose.onNodeWithTag("avatar-dialog-close").performClick()
            compose.onNodeWithTag("avatar-dialog").assertDoesNotExist()
            compose.runOnIdle { assertEquals(1, downloads); assertEquals(1, closes) }
        }
    }
    private fun screenshot(name: String) {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val original = instrumentation.uiAutomation.takeScreenshot()!!
        val small = android.graphics.Bitmap.createScaledBitmap(original, 360, original.height * 360 / original.width, true)
        val filename = "$name-${android.os.Build.VERSION.SDK_INT}-LIGHT.jpg"
        val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir("smoke"))
        check(directory.isDirectory || directory.mkdirs())
        val file = java.io.File(directory, filename)
        try {
            file.outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, it) }
            instrumentation.uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/aumakua-smoke").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            instrumentation.uiAutomation.executeShellCommand("cp ${file.absolutePath} /data/local/tmp/aumakua-smoke/$filename").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            instrumentation.uiAutomation.executeShellCommand("ls /data/local/tmp/aumakua-smoke/$filename").use {
                val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
                assertTrue("Offline screenshot could not be preserved: $output", output.contains(filename))
            }
        } finally { small.recycle(); original.recycle(); file.delete() }
    }

}
