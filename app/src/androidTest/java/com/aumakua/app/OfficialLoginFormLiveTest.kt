package com.aumakua.app

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.login.InstagramLoginActivity
import com.aumakua.app.ui.login.LoginPageInspector
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Tests the actual native login window, not a different Compose-only test host.
 * No credentials are supplied and authenticated login is not claimed. */
class OfficialLoginFormLiveTest {
    @Test fun productionWebViewRendersOfficialUsernameAndPasswordControls() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveLoginForm") == "true")
        ActivityScenario.launch(InstagramLoginActivity::class.java).use { scenario ->
            var ready = false
            var failure: String? = null
            runBlocking {
                withTimeout(60_000) {
                    while (!ready && failure == null) {
                        var view: android.webkit.WebView? = null
                        scenario.onActivity { view = it.browser; failure = it.lastFailureCode }
                        ready = withContext(Dispatchers.Main) {
                            val browser = view ?: return@withContext false
                            if (browser.url?.startsWith("https://www.instagram.com/") != true) false
                            else withTimeoutOrNull(1500) { LoginPageInspector.inspect(browser)?.formReady } == true
                        }
                        if (!ready && failure == null) delay(500)
                    }
                }
            }
            assertNull("Official production WebView refusal; not a successful login", failure)
            assertTrue("Native login window never rendered the official credential controls", ready)
            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            assertNotNull(screenshot)
            try {
                // A native light login window must not remain a black hardware surface.
                var bright = 0
                for (y in screenshot.height / 4 until screenshot.height * 3 / 4 step 12) {
                    for (x in screenshot.width / 4 until screenshot.width * 3 / 4 step 12) {
                        val pixel = screenshot.getPixel(x, y)
                        if (android.graphics.Color.red(pixel) > 80 || android.graphics.Color.green(pixel) > 80 || android.graphics.Color.blue(pixel) > 80) bright++
                    }
                }
                assertTrue("Visible DOM but black rendered native login surface", bright > 20)
            } finally { screenshot.recycle() }
        }
    }
}
