package com.aumakua.app

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.core.SettingsRepository
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class SettingsRedesignTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun aboutPrivacyAndQualityStayUsableAt360dpWithLargeFontAndPersianRtl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("aumakua_settings", 0)
        val originalLanguage = preferences.getString("language", SettingsRepository.Language.SYSTEM.name)
        val originalTheme = preferences.getString("theme_mode", SettingsRepository.ThemeMode.SYSTEM.name)
        val originalQuality = preferences.getString("default_quality", SettingsRepository.Quality.HIGHEST.name)
        val originalLastCheck = preferences.getLong("last_update_check", 0L)
        val originalFontScale = android.provider.Settings.System.getFloat(
            context.contentResolver,
            android.provider.Settings.System.FONT_SCALE,
            1f,
        )

        preferences.edit()
            .putString("language", SettingsRepository.Language.FA.name)
            .putString("theme_mode", SettingsRepository.ThemeMode.LIGHT.name)
            .putLong("last_update_check", System.currentTimeMillis())
            .commit()
        setSystemFontScale(instrumentation, 1.5f)

        try {
            val intent = Intent(context, MainActivity::class.java).putExtra("route", "settings")
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val content = activity.findViewById<View>(android.R.id.content)
                    content.layoutParams = content.layoutParams.apply {
                        width = (360 * activity.resources.displayMetrics.density).roundToInt()
                    }
                    content.requestLayout()
                }

                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("settings-quality-dropdown").fetchSemanticsNodes().isNotEmpty()
                }
                val container = (context.applicationContext as AumakuaApp).container
                val row = compose.onNodeWithTag("settings-quality-row").fetchSemanticsNode().boundsInRoot
                val dropdown = compose.onNodeWithTag("settings-quality-dropdown").fetchSemanticsNode().boundsInRoot
                assertTrue("Quality row must be laid out", row.width > 0f && row.height > 0f)
                assertBoundsContain(row, dropdown, "Quality selector must stay inside its row")
                compose.onNodeWithTag("settings-quality-dropdown").assertIsDisplayed()
                saveSettingsScreenshot("settings-fa-quality-${Build.VERSION.SDK_INT}-LIGHT")

                compose.onNodeWithTag("settings-quality-dropdown").performClick()
                compose.onNodeWithTag("choice-MAX_720").performClick()
                assertTrue(
                    container.settings.defaultQuality == SettingsRepository.Quality.MAX_720,
                )

                compose.onAllNodesWithTag("settings-version").assertCountEquals(1)
                val privacy = compose.onNodeWithTag("settings-privacy-container")
                privacy.assertExists()
                compose.onNodeWithTag("settings-hidden-profiles").assertExists()
                compose.onNodeWithTag("settings-hidden-profiles").performScrollTo()
                val privacyBounds = privacy.fetchSemanticsNode().boundsInRoot
                val hiddenBounds = compose.onNodeWithTag("settings-hidden-profiles").fetchSemanticsNode().boundsInRoot
                assertBoundsContain(
                    privacyBounds,
                    hiddenBounds,
                    "Hidden Profiles belongs inside the Privacy subsection",
                )
                centerSettingsNode("settings-about-identity")
                compose.onNodeWithTag("settings-about-identity").assertIsDisplayed()
                saveSettingsScreenshot("settings-fa-about-${Build.VERSION.SDK_INT}-LIGHT")

                // The GPL identity opens the license dialog without a separate license control.
                compose.onNodeWithTag("legal-notices-dialog").assertDoesNotExist()
                compose.onNodeWithTag("settings-about-identity").performScrollTo()
                compose.onNodeWithTag("settings-about-identity").performClick()
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithTag("legal-notices-dialog").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("legal-notices-dialog").assertExists()
                compose.onNodeWithTag("legal-notices-close").performClick()
                compose.onNodeWithTag("legal-notices-dialog").assertDoesNotExist()

                // Reload with dark colors while preserving the real Settings destination and app locale.
                container.settings.themeMode = SettingsRepository.ThemeMode.DARK
                scenario.recreate()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("settings-about-identity").fetchSemanticsNodes().isNotEmpty()
                }
                centerSettingsNode("settings-about-identity")
                compose.onNodeWithTag("settings-about-identity").assertIsDisplayed()
                saveSettingsScreenshot("settings-fa-about-${Build.VERSION.SDK_INT}-DARK")
                repeat(2) {
                    compose.onNodeWithTag("settings-scroll-content").performTouchInput { swipeDown() }
                }
                compose.onNodeWithTag("settings-quality-dropdown").assertIsDisplayed()
                saveSettingsScreenshot("settings-fa-quality-${Build.VERSION.SDK_INT}-DARK")

                // Persian string resources and RTL layout are active through the app's own locale handling.
                compose.onNodeWithTag("settings-about-identity").performScrollTo()
                compose.onNodeWithText("اوماکوا · com.aumakua.app · GPL-3.0-only").assertExists()
            }
        } finally {
            preferences.edit()
                .putString("language", originalLanguage)
                .putString("theme_mode", originalTheme)
                .putString("default_quality", originalQuality)
                .putLong("last_update_check", originalLastCheck)
                .commit()
            setSystemFontScale(instrumentation, originalFontScale)
        }
    }

    private fun centerSettingsNode(tag: String) {
        val scroll = compose.onNodeWithTag("settings-scroll-content")
        repeat(6) {
            val viewport = scroll.fetchSemanticsNode().boundsInRoot
            val target = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val offset = target.center.y - viewport.center.y
            if (abs(offset) < viewport.height * 0.12f) return
            scroll.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
                scrollBy(0f, offset)
            }
        }
        val viewport = scroll.fetchSemanticsNode().boundsInRoot
        val target = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Settings item $tag must be centered in the scroll viewport: target=$target viewport=$viewport",
            target.top >= viewport.top && target.bottom <= viewport.bottom,
        )
    }

    private fun assertBoundsContain(parent: Rect, child: Rect, message: String) {
        assertTrue(
            message,
            parent.left <= child.left + 1f && parent.top <= child.top + 1f &&
                parent.right + 1f >= child.right && parent.bottom + 1f >= child.bottom,
        )
    }

    private fun setSystemFontScale(instrumentation: android.app.Instrumentation, scale: Float) {
        val command = "settings put system font_scale $scale"
        instrumentation.uiAutomation.executeShellCommand(command).use {
            ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
    }

    private fun saveSettingsScreenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.waitForIdleSync()
        repeat(2) {
            val frame = CountDownLatch(1)
            instrumentation.runOnMainSync {
                android.view.Choreographer.getInstance().postFrameCallback { frame.countDown() }
            }
            check(frame.await(10, TimeUnit.SECONDS)) { "Settings screenshot frame did not render" }
        }
        val original = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val scaled = Bitmap.createScaledBitmap(original, 360, original.height * 360 / original.width, true)
        val directory = requireNotNull(context.getExternalFilesDir("smoke"))
        check(directory.isDirectory || directory.mkdirs())
        val image = File(directory, "$name.jpg")
        try {
            image.outputStream().use { check(scaled.compress(Bitmap.CompressFormat.JPEG, 50, it)) }
            instrumentation.uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/aumakua-smoke").use {
                ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            instrumentation.uiAutomation.executeShellCommand(
                "cp ${image.absolutePath} /data/local/tmp/aumakua-smoke/${image.name}",
            ).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        } finally {
            scaled.recycle()
            original.recycle()
            image.delete()
        }
    }
}
