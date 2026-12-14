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
    @Test fun browserFetchValidatesIdentityWithoutPrivacyFieldOrExternalRequests() = verifyFixture(true, 200, "123")
    @Test fun tokenlessSessionUsesSameBrowserIdentityEndpoint() = verifyFixture(false, 200, "123")
    @Test fun tokenlessSessionRejectsDifferentAccountIdentity() = verifyFixture(false, 200, "456", com.aumakua.app.core.AppError.LoginRequired)
    @Test fun rateLimitIsNotRetriedThroughAnotherEndpoint() = verifyFixture(false, 429, "123", com.aumakua.app.core.AppError.RateLimited)
    @Test fun challengeIsNotMistakenForSuccessfulLogin() = verifyFixture(false, 200, "123", com.aumakua.app.core.AppError.Challenge)

    @Test fun unsupportedWebFormFallsBackOnceToCurrentIdentity() = verifyFixture(false, 200, "123", currentStatus = 404)
    @Test fun currentUserWithoutServerNumericIdCannotBorrowCookieIdentity() = verifyFixture(false, 200, "", com.aumakua.app.core.AppError.LoginRequired, currentStatus = 404)

    private fun verifyFixture(tokens: Boolean, status: Int, id: String, expectedError: com.aumakua.app.core.AppError? = null,
                              currentStatus: Int = 200) {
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
                            val edit = url.path == "/api/v1/accounts/current_user/"
                            val valid = url.scheme == "https" && url.host == "www.instagram.com" &&
                                (url.path == "/api/v1/accounts/edit/web_form_data/" || edit && currentStatus in listOf(404, 405))
                            if (valid) calls.incrementAndGet()
                            val body = if (expectedError is com.aumakua.app.core.AppError.Challenge) """{"status":"fail","message":"challenge_required"}"""
                                else if (edit) """{"form_data":{"user_id":"$id","username":"sample"}}"""
                                else if (valid) """{"user":{"pk":"$id","username":"sample"}}""" else "{}"
                            return WebResourceResponse("application/json", "UTF-8",
                                if (!valid) 403 else if (!edit && currentStatus != 200) currentStatus else status,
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
                    if (expectedError != null) { assertEquals(expectedError, e); assertEquals(if (currentStatus in listOf(404, 405)) 2 else 1, calls.get()); return }
                    throw AssertionError("Browser verification failed: ${e.messageKey}; stage=${(e as? com.aumakua.app.core.AppError.PublicAccessBlocked)?.stage}; intercepted=${calls.get()}")
                }
                assertNull("Expected verifier to reject this candidate", expectedError)
                assertEquals("sample", profile.username)
                assertFalse(profile.privacyKnown)
                assertEquals(if (currentStatus in listOf(404, 405)) 2 else 1, calls.get())
            } finally { scenario.onActivity { browser.destroy() } }
        }
    }
}
