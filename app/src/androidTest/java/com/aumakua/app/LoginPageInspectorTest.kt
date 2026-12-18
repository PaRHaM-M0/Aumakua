package com.aumakua.app

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.login.LoginPageInspector
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real visible Chromium DOM, offline. A page-finished callback alone is not login UI. */
@RunWith(AndroidJUnit4::class)
class LoginPageInspectorTest {
    private fun inspect(html: String, assertSnapshot: (LoginPageInspector.Snapshot) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var view: WebView
            val loaded = CountDownLatch(1)
            scenario.onActivity { activity ->
                view = WebView(activity)
                view.settings.javaScriptEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(v: WebView, request: android.webkit.WebResourceRequest) =
                        android.webkit.WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                    override fun onPageFinished(v: WebView, url: String) { loaded.countDown() }
                }
                activity.setContentView(view)
                view.loadDataWithBaseURL("https://www.instagram.com/", html, "text/html", "UTF-8", null)
            }
            try {
                assertTrue(loaded.await(10, TimeUnit.SECONDS))
                val snapshot = runBlocking {
                    withContext(Dispatchers.Main) {
                        delay(300) // Allow the attached WebView's first layout after loadData.
                        LoginPageInspector.inspect(view)!!
                    }
                }
                assertSnapshot(snapshot)
            } finally { scenario.onActivity { view.stopLoading(); view.destroy() } }
        }
    }

    @Test fun blankDarkShellIsNotAReadyLoginPage() = inspect("<html><body style='background:#0b0e12'></body></html>") {
        assertTrue(it.blank)
        assertEquals(0, it.visibleControls)
    }

    @Test fun actualLoginControlsAreVisibleWithoutReadingTheirValues() = inspect("""<html><body>
        <input name="username" value="SYNTHETIC_VALUE_NOT_EXPORTED"><input type="password" value="SYNTHETIC_SECRET_NOT_EXPORTED">
        <button>Log in</button></body></html>""") {
        assertFalse(it.blank)
        assertEquals(3, it.visibleControls)
        assertTrue(it.formReady)
        assertFalse(it.toString().contains("SYNTHETIC"))
    }

    @Test fun hiddenBootstrapInputsDoNotMakeAnEmptyPageReady() = inspect("""<html><body>
        <input type="hidden" value="SYNTHETIC_TOKEN"><input style="display:none" name="username"></body></html>""") {
        assertTrue(it.blank)
        assertFalse(it.formReady)
    }

    @Test fun securityCheckTextIsNotMisclassifiedAsAnEmptyPage() = inspect("""<html><body>
        Please complete the security check to continue signing in.</body></html>""") {
        assertFalse(it.blank)
    }
}
