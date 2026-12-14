package com.aumakua.app

import android.annotation.SuppressLint
import android.webkit.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.login.LoginViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Full browser cookie capture -> verifier -> encrypted session, with synthetic
 * same-origin HTTP responses. This is deliberately NOT a real-account login test. */
@RunWith(AndroidJUnit4::class)
class LoginCaptureIntegrationTest {
    @Test fun continueBeforeInstagramIsReadyShowsFeedbackInsteadOfDoingNothing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val container = (instrumentation.targetContext.applicationContext as AumakuaApp).container
        val before = container.session.get()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val browser = WebView(activity)
                try {
                    val vm = LoginViewModel(container)
                    vm.onCookiesDetected(browser, retry = true)
                    assertTrue(vm.state.value is LoginViewModel.State.Failed)
                    assertEquals(before, container.session.get())
                } finally { browser.destroy() }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test fun browserCookiesBecomeVerifiedEncryptedSessionWithoutImplicitConsent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val container = (instrumentation.targetContext.applicationContext as AumakuaApp).container
        val previous = container.session.get()
        val previousConsent = container.settings.publicAccountUserId
        val manager = CookieManager.getInstance()
        val cookieReady = CountDownLatch(3)
        val loaded = CountDownLatch(1)
        lateinit var browser: WebView
        val vm = LoginViewModel(container)
        try {
            container.session.clear()
            container.settings.publicAccountUserId = null
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    manager.setAcceptCookie(true)
                    for ((name, value) in mapOf("sessionid" to "SYNTHETIC_CAPTURE", "ds_user_id" to "123", "csrftoken" to "SYNTHETIC_CSRF")) {
                        manager.setCookie("https://www.instagram.com/", "$name=$value; Path=/; Secure; HttpOnly") { cookieReady.countDown() }
                    }
                    browser = WebView(activity).apply {
                        settings.javaScriptEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) { loaded.countDown() }
                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse {
                                val url = request!!.url
                                val home = url.path == "/"
                                val identity = url.scheme == "https" && url.host == "www.instagram.com" && url.path == "/api/v1/accounts/edit/web_form_data/"
                                val body = when {
                                    home -> "<html>No Relay tokens in this mobile fixture</html>"
                                    identity -> """{"status":"ok","user":{"pk":"123","username":"sample"}}"""
                                    else -> "{}"
                                }
                                return WebResourceResponse(if (home) "text/html" else "application/json", "UTF-8",
                                    if (home || identity) 200 else 403, "Fixture", emptyMap(), body.byteInputStream())
                            }
                        }
                        loadDataWithBaseURL("https://www.instagram.com/", "<html>Authenticated fixture</html>", "text/html", "UTF-8", "https://www.instagram.com/")
                    }
                    activity.setContentView(browser)
                }
                assertTrue(cookieReady.await(10, TimeUnit.SECONDS))
                assertTrue(loaded.await(20, TimeUnit.SECONDS))
                scenario.onActivity { vm.onCookiesDetected(browser, retry = true) }
                val state = runBlocking { withTimeout(30_000) {
                    vm.state.first { it is LoginViewModel.State.Success || it is LoginViewModel.State.Failed }
                } }
                assertTrue("Synthetic capture must complete, not remain idle/verifying", state is LoginViewModel.State.Success)
                val stored = container.session.get()!!
                assertEquals("sample", stored.username)
                assertEquals("123", stored.userId)
                assertEquals("SYNTHETIC_CAPTURE", stored.cookies["sessionid"])
                assertFalse("Logging in alone must not enable public account downloads", container.publicAccountMode())
                scenario.onActivity { assertEquals(browser.settings.userAgentString, stored.webUserAgent); browser.destroy() }
            }
        } finally {
            instrumentation.runOnMainSync {
                for (name in listOf("sessionid", "ds_user_id", "csrftoken"))
                    manager.setCookie("https://www.instagram.com/", "$name=; Path=/; Secure; HttpOnly; Max-Age=0")
                manager.flush()
            }
            if (previous == null) container.session.clear() else container.session.save(previous)
            container.settings.publicAccountUserId = previousConsent
        }
    }
}
