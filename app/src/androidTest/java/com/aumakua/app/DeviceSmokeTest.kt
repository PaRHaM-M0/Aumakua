package com.aumakua.app

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import android.view.Choreographer
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.luminance
import org.junit.Rule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Offline device tests: actual app startup and glass rendering, not Instagram success tests. */
@RunWith(AndroidJUnit4::class)
class DeviceSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun homeAndGlassRenderWithoutCrashing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val prefs = context.getSharedPreferences("aumakua_settings", 0)
        for (mode in listOf("LIGHT", "LIQUID_GLASS", "DARK")) {
            assertTrue(prefs.edit().putString("theme_mode", mode).commit())
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> assertFalse(activity.isFinishing) }
                // Wait for real frame callbacks rather than arbitrary sleeps.
                repeat(3) {
                    val frame = CountDownLatch(1)
                    instrumentation.runOnMainSync {
                        Choreographer.getInstance().postFrameCallback { frame.countDown() }
                    }
                    assertTrue("UI frame did not render", frame.await(20, TimeUnit.SECONDS))
                }
                compose.onNodeWithTag("home-title").assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                val action = compose.onNodeWithTag("home-title").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
                assertTrue(action?.invoke(layouts) == true)
                val titleStyle = layouts.first().layoutInput.style
                assertEquals("Only the home wordmark uses Damion",
                    androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(R.font.damion_regular)), titleStyle.fontFamily)
                assertEquals(androidx.compose.ui.text.font.FontWeight.Normal, titleStyle.fontWeight)
                val titleInk = titleStyle.color
                if (mode == "DARK") assertTrue("Dark title must not be black", titleInk.luminance() > 0.7f)
                if (mode == "LIGHT") assertTrue("Light title must be dark", titleInk.luminance() < 0.1f)
                val home = compose.onNodeWithTag("tab-home").getUnclippedBoundsInRoot()
                val downloads = compose.onNodeWithTag("tab-downloads").getUnclippedBoundsInRoot()
                assertEquals((home.bottom - home.top).value, (downloads.bottom - downloads.top).value, 0.1f)
                assertEquals(home.top.value, downloads.top.value, 0.1f)
                compose.onNodeWithTag("tab-downloads").performClick()
                val after = compose.onNodeWithTag("tab-downloads").getUnclippedBoundsInRoot()
                assertEquals("Selected destination cannot jump", downloads.top.value, after.top.value, 0.1f)
                compose.onNodeWithTag("tab-home").performClick()
                compose.onNodeWithTag("home-title").assertIsDisplayed()
                compose.onNodeWithTag("tab-home").performClick()
                compose.onNodeWithTag("home-title").assertIsDisplayed()
                compose.onNodeWithTag("tab-downloads").performClick()
                compose.waitForIdle()
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.waitForIdle()
                compose.onNodeWithTag("home-title").assertIsDisplayed()
                compose.onNodeWithTag("home-batch").performScrollTo().performClick()
                compose.onNodeWithTag("batch-editor").performTextInput((1..200).joinToString("\n") { "https://www.instagram.com/p/Test$it/" })
                compose.onNodeWithTag("batch-start").performScrollTo().assertIsEnabled()
                val editorBounds = compose.onNodeWithTag("batch-editor").getUnclippedBoundsInRoot()
                val scanBounds = compose.onNodeWithTag("batch-start").getUnclippedBoundsInRoot()
                assertTrue("Batch scan controls must be below, not overlaid on the editor", scanBounds.top >= editorBounds.bottom)
                compose.onNodeWithTag("batch-editor").performTextClearance()
                compose.onNodeWithTag("batch-editor").performTextInput("notes\nhttps://www.instagram.com/p/Fixture/?utm_source=share\nhttps://unsupported.example/item")
                compose.onNodeWithTag("batch-start").assertIsEnabled()
                compose.onNodeWithTag("batch-clean").performScrollTo().performClick()
                val cleaned = compose.onNodeWithTag("batch-editor").fetchSemanticsNode()
                    .config[SemanticsProperties.EditableText].text
                assertEquals("1. https://www.instagram.com/p/Fixture", cleaned)
                compose.onNodeWithTag("batch-editor").performTextClearance()
                compose.onNodeWithTag("batch-editor").performTextInput("only random words, no links")
                compose.onNodeWithTag("batch-start").assertIsNotEnabled()
                compose.onNodeWithTag("batch-no-links").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("batch-editor").performScrollTo().performTextClearance()
                compose.onNodeWithTag("batch-editor").performTextInput("https://www.instagram.com/p/Fixture/")
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                compose.waitForIdle()
                saveScreenshot(instrumentation, context, "batch-${Build.VERSION.SDK_INT}-$mode")
                compose.onNodeWithTag("batch-back").performClick()
                // A visible incoming Home title does not mean the outgoing batch
                // destination/IME transition is gone. Do not click a transient tab.
                compose.waitUntil(10_000) {
                    compose.onAllNodes(androidx.compose.ui.test.hasTestTag("batch-editor"), useUnmergedTree = true)
                        .fetchSemanticsNodes().isEmpty()
                }
                compose.onNodeWithTag("home-title").assertIsDisplayed()
                compose.onNodeWithTag("tab-home").assertIsSelected()
                compose.onNodeWithTag("tab-settings").performClick()
                // Navigation transitions can finish after Compose's immediate idle.
                // Wait for the destination, not a guessed sleep or a retried click.
                try {
                    compose.waitUntil(10_000) {
                        compose.onAllNodes(androidx.compose.ui.test.hasTestTag("settings-quality-dropdown"), useUnmergedTree = true)
                            .fetchSemanticsNodes().size == 1
                    }
                } catch (error: Throwable) {
                    val tags = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.TestTag), useUnmergedTree = true)
                        .fetchSemanticsNodes().mapNotNull { if (it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.TestTag)) it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] else null }
                    throw AssertionError("settings destination missing quality: mode=$mode tags=$tags", error)
                }
                compose.onNodeWithTag("tab-settings").assertIsSelected()
                val qualitySelector = compose.onNodeWithTag("settings-quality-dropdown", useUnmergedTree = true)
                val selectorBounds = qualitySelector.performScrollTo().getUnclippedBoundsInRoot()
                assertTrue("Quality selector must retain readable width", (selectorBounds.right - selectorBounds.left).value >= 100)
                assertTrue("Quality selector cannot become a vertical sliver", (selectorBounds.bottom - selectorBounds.top).value < 100)
                qualitySelector.performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodes(androidx.compose.ui.test.hasTestTag("choice-MAX_480"), useUnmergedTree = true)
                        .fetchSemanticsNodes().size == 1
                }
                compose.onNodeWithTag("choice-MAX_480", useUnmergedTree = true).performClick()
                compose.waitForIdle()
                saveScreenshot(instrumentation, context, "settings-${Build.VERSION.SDK_INT}-$mode")
                compose.onNodeWithTag("tab-home").performClick()
                compose.waitForIdle()
                instrumentation.waitForIdleSync()
                saveScreenshot(instrumentation, context, "home-${Build.VERSION.SDK_INT}-$mode")
            }
        }
    }
    @Test fun completedDownloadShowsCompactPersistedMetrics() = kotlinx.coroutines.runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val container = (context.applicationContext as AumakuaApp).container
        val dao = container.db.downloadDao()
        val id = dao.insert(com.aumakua.app.data.db.DownloadTaskEntity(title = "Offline statistics fixture", source = "offline",
            kind = "EXTERNAL", state = "DONE", progress = 100, totalItems = 1, doneItems = 1, errorKey = null,
            errorDetail = null, outputPath = null, createdAt = System.currentTimeMillis(), finishedAt = 1,
            payload = null, mode = "FILES", transferredBytes = 19L * 1024 * 1024, activeMillis = 12_000,
            averageBytesPerSecond = 19L * 1024 * 1024 / 12))
        try {
            assertTrue(context.getSharedPreferences("aumakua_settings", 0).edit().putString("theme_mode", "LIGHT").commit())
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(20_000) {
                    runCatching { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("tab-downloads"))
                        .fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
                }
                compose.onNodeWithTag("tab-downloads").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodes(androidx.compose.ui.test.hasTestTag("download-task-$id")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("download-duration-$id").assertIsDisplayed()
                compose.onNodeWithTag("download-average-$id").assertIsDisplayed()
                saveScreenshot(instrumentation, context, "downloads-${Build.VERSION.SDK_INT}-LIGHT")
            }
        } finally { dao.getById(id)?.let { dao.delete(it) } }
    }

    private fun saveScreenshot(instrumentation: android.app.Instrumentation, context: android.content.Context, name: String) {
                val screenshot = instrumentation.uiAutomation.takeScreenshot()
                assertNotNull("No screenshot", screenshot)
                val dir = context.getExternalFilesDir("smoke")!!
                assertTrue(dir.isDirectory || dir.mkdirs())
                File(dir, "$name.png").outputStream().use {
                    assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                val thumbnail = Bitmap.createScaledBitmap(screenshot, 360, screenshot.height * 360 / screenshot.width, true)
                File(dir, "$name.jpg").outputStream().use {
                    assertTrue(thumbnail.compress(Bitmap.CompressFormat.JPEG, 60, it))
                }
                // Gradle uninstalls the target app at the end of connected tests, deleting
                // its external files. Preserve only offline evidence in shell-owned storage.
                val image = File(dir, "$name.jpg")
                instrumentation.uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/aumakua-smoke").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                }
                instrumentation.uiAutomation.executeShellCommand("cp ${image.absolutePath} /data/local/tmp/aumakua-smoke/${image.name}").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                }
                thumbnail.recycle()
                screenshot.recycle()
    }

}
