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

    @Test fun webEditFormUsernameIsBoundToServerNumericIdentity() = verifyFixture(false, 200, "123", formOnly = true)
    @Test fun webEditFormCannotBindAnotherUsersNumericId() = verifyFixture(false, 200, "456", com.aumakua.app.core.AppError.LoginRequired, formOnly = true)
    @Test fun profileLookupCannotReplaceTheAuthenticatedFormUsername() = verifyFixture(false, 200, "123", com.aumakua.app.core.AppError.LoginRequired,
        formOnly = true, profileUsername = "someone_else")

    @Test fun namedRuntimeViewerRecognizesAlreadySignedInFeedWithoutRestrictedIdentityFetch() = verifyFixture(false, 200, "123", viewerModule = "runtime")
    @Test fun namedJsonViewerRecognizesSignedInFeedWithoutRestrictedIdentityFetch() = verifyFixture(false, 200, "123", viewerModule = "json")
    @Test fun namedViewerCannotAuthenticateDifferentCookieAccount() = verifyFixture(false, 200, "456", com.aumakua.app.core.AppError.LoginRequired, viewerModule = "json")
    @Test fun arbitraryProfileDataDoesNotProveActingViewer() = verifyFixture(false, 200, "123", viewerModule = "untrusted")

    @Test fun conflictingNamedViewerIdsCannotAuthenticate() = verifyFixture(false, 200, "123", com.aumakua.app.core.AppError.LoginRequired, viewerModule = "conflict")
    @Test fun topLevelNamedViewerIdIsSupported() = verifyFixture(false, 200, "123", viewerModule = "top")

    private fun verifyFixture(tokens: Boolean, status: Int, id: String, expectedError: com.aumakua.app.core.AppError? = null,
                              currentStatus: Int = 200, formOnly: Boolean = false, profileUsername: String = "sample", viewerModule: String = "") {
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
                            val lookup = formOnly && url.path == "/api/v1/users/web_profile_info/" && url.getQueryParameter("username") == "sample"
                            val valid = url.scheme == "https" && url.host == "www.instagram.com" &&
                                (url.path == "/api/v1/accounts/edit/web_form_data/" || edit && currentStatus in listOf(404, 405) || lookup)
                            if (valid) calls.incrementAndGet()
                            val body = if (expectedError is com.aumakua.app.core.AppError.Challenge) """{"status":"fail","message":"challenge_required"}"""
                                else if (lookup) """{"data":{"user":{"id":"$id","username":"$profileUsername"}}}"""
                                else if (formOnly) """{"form_data":{"username":"sample"},"status":"ok"}"""
                                else if (edit) """{"user":{"pk":"$id","username":"sample"}}"""
                                else if (valid) """{"user":{"pk":"$id","username":"sample"}}""" else "{}"
                            return WebResourceResponse("application/json", "UTF-8",
                                if (!valid) 403 else if (!edit && currentStatus != 200) currentStatus else status,
                                "Test", mapOf("Access-Control-Allow-Origin" to "https://www.instagram.com"), body.byteInputStream())
                        }
                    }
                    val module = when (viewerModule) {
                        "conflict" -> """<script>window.require=function(n){if(n==='PolarisViewer')return {id:'456',data:{id:'$id',username:'sample'}};throw Error('absent');};</script>"""
                        "top" -> """<script>window.require=function(n){if(n==='PolarisViewer')return {id:'$id',data:{username:'sample'}};throw Error('absent');};</script>"""
                        "runtime" -> """<script>window.require=function(n){if(n==='PolarisViewer')return {data:{id:'$id',username:'sample'}};throw Error('absent');};</script>"""
                        "json" -> """<script type="application/json">{"require":[["ScheduledServerJS",[],{"__bbox":{"define":[["PolarisViewer",[],{"data":{"id":"$id","username":"sample"}},123]]}}]]}</script>"""
                        "untrusted" -> """<script type="application/json">{"data":{"user":{"id":"456","username":"someone_else"}}}</script>"""
                        else -> ""
                    }
                    loadDataWithBaseURL("https://www.instagram.com/", "<html><body>Synthetic login fixture$module</body></html>", "text/html", "UTF-8", "https://www.instagram.com/")
                }
                activity.setContentView(browser)
            }
            try {
                assertTrue(loaded.await(20, TimeUnit.SECONDS))
                val profile = try {
                    runBlocking { withContext(Dispatchers.Main) { BrowserLoginVerifier.verify(browser, "123") } }
                } catch (e: com.aumakua.app.core.AppError) {
                    if (expectedError != null) { assertEquals(expectedError, e); assertEquals(if (viewerModule in listOf("runtime", "json", "conflict", "top")) 0 else if (formOnly || currentStatus in listOf(404, 405)) 2 else 1, calls.get()); return }
                    throw AssertionError("Browser verification failed: ${e.messageKey}; stage=${(e as? com.aumakua.app.core.AppError.PublicAccessBlocked)?.stage}; intercepted=${calls.get()}")
                }
                assertNull("Expected verifier to reject this candidate", expectedError)
                assertEquals("sample", profile.username)
                assertFalse(profile.privacyKnown)
                assertEquals(if (viewerModule in listOf("runtime", "json", "conflict", "top")) 0 else if (formOnly || currentStatus in listOf(404, 405)) 2 else 1, calls.get())
            } finally { scenario.onActivity { browser.destroy() } }
        }
    }
}
