package com.aumakua.app

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.login.BrowserLoginVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Real Chromium JS/fetch with an intercepted synthetic endpoint, not a live IG test. */
@RunWith(AndroidJUnit4::class)
class BrowserLoginVerifierTest {
    @SuppressLint("SetJavaScriptEnabled")
    @Test fun browserFetchValidatesIdentityWithoutPrivacyFieldOrExternalRequests() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var browser: WebView
            val loaded = CountDownLatch(1)
            val calls = AtomicInteger()
            scenario.onActivity { activity ->
                browser = WebView(activity).apply {
                    settings.javaScriptEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) { loaded.countDown() }
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse {
                            val url = request!!.url
                            val home = url.path == "/"
                            val valid = url.scheme == "https" && url.host == "www.instagram.com" &&
                                (home || url.path == "/api/graphql")
                            if (valid) calls.incrementAndGet()
                            val body = if (home) """<script>["DTSGInitialData",[],{"token":"FAKE_DTSG"},1];["LSD",[],{"token":"FAKE_LSD"},1];{"IG_USER_EIMU":"456789"}</script>"""
                                else if (valid) """{"data":{"user":{"pk":"123","username":"sample"}}}""" else "{}"
                            return WebResourceResponse(if (home) "text/html" else "application/json", "UTF-8", if (valid) 200 else 403,
                                "Test", mapOf("Access-Control-Allow-Origin" to "https://www.instagram.com"), body.byteInputStream())
                        }
                    }
                    loadDataWithBaseURL("https://www.instagram.com/", "<html><body>Synthetic login fixture</body></html>", "text/html", "UTF-8", "https://www.instagram.com/")
                }
                activity.setContentView(browser)
            }
            try {
                assertTrue(loaded.await(20, TimeUnit.SECONDS))
                val profile = try {
                    runBlocking { withContext(Dispatchers.Main) { BrowserLoginVerifier.verify(browser, "123") } }
                } catch (e: com.aumakua.app.core.AppError) {
                    throw AssertionError("Browser verification failed: ${e.messageKey}; stage=${(e as? com.aumakua.app.core.AppError.PublicAccessBlocked)?.stage}; intercepted=${calls.get()}")
                }
                assertEquals("sample", profile.username)
                assertFalse(profile.privacyKnown)
                assertEquals(2, calls.get())
            } finally { scenario.onActivity { browser.destroy() } }
        }
    }
}
