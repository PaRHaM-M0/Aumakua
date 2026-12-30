package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.di.AppContainer
import com.aumakua.app.ui.settings.SettingsScreen
import com.aumakua.app.ui.theme.AumakuaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsRedesignTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun aboutPrivacyAndQualityStayUsableAt360dpWithLargeFont() {
        var appearance by mutableStateOf(com.aumakua.app.core.SettingsRepository.ThemeMode.LIGHT)
        lateinit var container: AppContainer
        lateinit var originalQuality: com.aumakua.app.core.SettingsRepository.Quality
        var originalLastUpdateCheckAt = 0L
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                container = AppContainer(activity)
                originalQuality = container.settings.defaultQuality
                originalLastUpdateCheckAt = container.settings.lastUpdateCheckAt
                // Keep the test deterministic and avoid an automatic network update check.
                container.settings.lastUpdateCheckAt = System.currentTimeMillis()
                activity.setContent {
                    AumakuaTheme(mode = appearance) {
                        val current = LocalDensity.current
                        val deviceConfig = LocalConfiguration.current
                        val persianConfig = remember(deviceConfig) {
                            android.content.res.Configuration(deviceConfig).apply {
                                setLocale(java.util.Locale.forLanguageTag("fa"))
                            }
                        }
                        val baseContext = LocalContext.current
                        val resultRegistryOwner = generateSequence(baseContext) {
                            (it as? android.content.ContextWrapper)?.baseContext
                        }.filterIsInstance<ActivityResultRegistryOwner>().first()
                        val persianContext = remember(baseContext, persianConfig) {
                            object : android.content.ContextWrapper(
                                baseContext.createConfigurationContext(persianConfig),
                            ), ActivityResultRegistryOwner {
                                override val activityResultRegistry
                                    get() = resultRegistryOwner.activityResultRegistry
                            }
                        }
                        CompositionLocalProvider(
                            LocalContext provides persianContext,
                            LocalDensity provides Density(current.density, 1.5f),
                            LocalConfiguration provides persianConfig,
                            LocalLayoutDirection provides LayoutDirection.Rtl,
                        ) {
                            Box(Modifier.width(360.dp).fillMaxHeight()) {
                                SettingsScreen(container, onThemeChanged = {}, onOpenLogin = {})
                            }
                        }
                    }
                }
            }

            compose.waitForIdle()
            val row = compose.onNodeWithTag("settings-quality-row").fetchSemanticsNode().boundsInRoot
            val dropdown = compose.onNodeWithTag("settings-quality-dropdown").fetchSemanticsNode().boundsInRoot
            assertTrue("Quality row must be laid out", row.width > 0f && row.height > 0f)
            assertBoundsContain(row, dropdown, "Quality selector must stay inside its row")
            compose.onNodeWithTag("settings-quality-dropdown").assertIsDisplayed()
            saveSettingsScreenshot("settings-fa-quality-${android.os.Build.VERSION.SDK_INT}-LIGHT")
            compose.onNodeWithTag("settings-quality-dropdown").performClick()
            compose.onNodeWithTag("choice-MAX_720").performClick()
            assertTrue(container.settings.defaultQuality == com.aumakua.app.core.SettingsRepository.Quality.MAX_720)

            compose.onAllNodesWithTag("settings-version").assertCountEquals(1)
            val privacy = compose.onNodeWithTag("settings-privacy-container")
            privacy.assertExists()
            compose.onNodeWithTag("settings-hidden-profiles").assertExists()
            compose.onNodeWithTag("settings-hidden-profiles").performScrollTo()
            val privacyBounds = privacy.fetchSemanticsNode().boundsInRoot
            val hiddenBounds = compose.onNodeWithTag("settings-hidden-profiles").fetchSemanticsNode().boundsInRoot
            assertBoundsContain(privacyBounds, hiddenBounds, "Hidden Profiles belongs inside the Privacy subsection")
            saveSettingsScreenshot("settings-fa-about-${android.os.Build.VERSION.SDK_INT}-LIGHT")

            compose.runOnIdle { appearance = com.aumakua.app.core.SettingsRepository.ThemeMode.DARK }
            compose.waitForIdle()
            saveSettingsScreenshot("settings-fa-about-${android.os.Build.VERSION.SDK_INT}-DARK")
            compose.onNodeWithTag("settings-quality-dropdown").performScrollTo()
            saveSettingsScreenshot("settings-fa-quality-${android.os.Build.VERSION.SDK_INT}-DARK")

            // Persian/RTL resources render correctly, and the GPL identity is the legal-notices trigger.
            compose.onNodeWithText("اوماکوا · com.aumakua.app · GPL-3.0-only").assertExists()
            compose.onNodeWithTag("legal-notices-dialog").assertDoesNotExist()
            compose.onNodeWithTag("settings-about-identity").performScrollTo()
            compose.onNodeWithTag("settings-about-identity").performClick()
            compose.onNodeWithTag("legal-notices-dialog").assertExists()
        }
        container.settings.defaultQuality = originalQuality
        container.settings.lastUpdateCheckAt = originalLastUpdateCheckAt
    }

    private fun assertBoundsContain(parent: androidx.compose.ui.geometry.Rect, child: androidx.compose.ui.geometry.Rect, message: String) {
        assertTrue(message,
            parent.left <= child.left + 1f && parent.top <= child.top + 1f &&
                parent.right + 1f >= child.right && parent.bottom + 1f >= child.bottom)
    }

    private fun saveSettingsScreenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.waitForIdleSync()
        repeat(2) {
            val frame = java.util.concurrent.CountDownLatch(1)
            instrumentation.runOnMainSync {
                android.view.Choreographer.getInstance().postFrameCallback { frame.countDown() }
            }
            check(frame.await(10, java.util.concurrent.TimeUnit.SECONDS)) { "Settings screenshot frame did not render" }
        }
        val original = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val scaled = android.graphics.Bitmap.createScaledBitmap(
            original,
            360,
            original.height * 360 / original.width,
            true,
        )
        val directory = requireNotNull(context.getExternalFilesDir("smoke"))
        check(directory.isDirectory || directory.mkdirs())
        val image = java.io.File(directory, "$name.jpg")
        try {
            image.outputStream().use { check(scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 50, it)) }
            instrumentation.uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/aumakua-smoke").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            instrumentation.uiAutomation.executeShellCommand("cp ${image.absolutePath} /data/local/tmp/aumakua-smoke/${image.name}").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        } finally {
            scaled.recycle()
            original.recycle()
            image.delete()
        }
    }
}
