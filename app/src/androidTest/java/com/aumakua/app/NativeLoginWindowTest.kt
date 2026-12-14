package com.aumakua.app

import android.view.View
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.login.InstagramLoginActivity
import com.aumakua.app.ui.login.LoginPageInspector
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Offline native-surface test. Synthetic markup is NOT a successful official login. */
@RunWith(AndroidJUnit4::class)
class NativeLoginWindowTest {
    @Test fun nativeWindowAttachesSoftwareWebViewWithVisibleControlsAndUsableBounds() {
        val loaded = CountDownLatch(1)
        ActivityScenario.launch(InstagramLoginActivity::class.java).use { scenario ->
            lateinit var view: android.webkit.WebView
            scenario.onActivity { activity ->
                view = requireNotNull(activity.browser)
                view.stopLoading()
                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(v: android.webkit.WebView, request: android.webkit.WebResourceRequest) =
                        android.webkit.WebResourceResponse("text/plain", "UTF-8", "".byteInputStream())
                    override fun onPageFinished(v: android.webkit.WebView, url: String) { loaded.countDown() }
                }
                view.loadDataWithBaseURL("https://www.instagram.com/", """<html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="background:white;color:black">
                    <h1>Offline rendering fixture</h1><input name="username" autocomplete="username">
                    <input type="password"><button>Log in</button></body></html>""", "text/html", "UTF-8", null)
            }
            runBlocking { withContext(Dispatchers.Main) {
                // Android 10 does not reliably deliver onPageFinished for loadData
                // after stopping a navigation. Wait for the actual form, not that event.
                withTimeout(20_000) {
                    while (LoginPageInspector.inspect(view)?.formReady != true) delay(100)
                }
                assertTrue(view.isAttachedToWindow)
                assertEquals(View.LAYER_TYPE_SOFTWARE, view.layerType)
                assertEquals(View.VISIBLE, view.visibility)
                assertTrue("Native WebView has no width", view.width > 200)
                assertTrue("Native WebView has no usable height", view.height > 200)
                val bounds = android.graphics.Rect()
                assertTrue(view.getGlobalVisibleRect(bounds))
                assertEquals(view.height, bounds.height())
                assertTrue(withTimeout(5_000) { LoginPageInspector.inspect(view)!!.formReady })
                // Only metadata/control geometry is inspected, never any field value.
            } }
        }
    }
}
