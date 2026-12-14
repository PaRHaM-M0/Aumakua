package com.aumakua.app

import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.login.InstagramLoginWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Real production WebView with no injected HTML/cookies/credentials. This tests
 * form rendering ONLY, never pretends to prove successful account authentication. */
class OfficialLoginFormLiveTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun productionWebViewRendersOfficialUsernameAndPasswordControls() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveLoginForm") == "true")
        var browser: WebView? = null
        val refusal = AtomicBoolean(false)
        val failureCode = java.util.concurrent.atomic.AtomicReference("none")
        compose.runOnUiThread { compose.activity.setContent {
            InstagramLoginWebView(false, onBlank = {}, onLoading = {},
                onError = { refusal.set(true) }, onSessionDetected = {},
                onViewCreated = { browser = it }, modifier = Modifier.fillMaxSize(),
                onFailureCode = { failureCode.set(it) })
        } }
        try {
            var formReady = false
            compose.waitUntil(60_000) {
                if (refusal.get()) true else {
                    val view = browser
                    if (view != null) {
                        val ready = runBlocking { withContext(Dispatchers.Main) {
                            if (view.url?.startsWith("https://www.instagram.com/") != true) false
                            else suspendCancellableCoroutine<Boolean> { continuation ->
                                // Read control geometry only. Never input values or page HTML.
                                view.evaluateJavascript("""(function(){
                                    const visible=e=>{const r=e.getBoundingClientRect();return r.width>0&&r.height>0;};
                                    return JSON.stringify({username:[...document.querySelectorAll('input[name=username],input[autocomplete=username]')].some(visible),
                                    password:[...document.querySelectorAll('input[type=password]')].some(visible)});
                                })()""".trimIndent()) { raw ->
                                    val found = runCatching {
                                        val json = JSONObject(JSONTokener(raw).nextValue() as String)
                                        json.getBoolean("username") && json.getBoolean("password")
                                    }.getOrDefault(false)
                                    if (continuation.isActive) continuation.resume(found)
                                }
                            }
                        } }
                        if (ready) formReady = true
                    }
                    formReady
                }
            }
            assertFalse("Official production WebView refusal (${failureCode.get()}); not a successful login", refusal.get())
            assertTrue("Official username/password controls did not render; account login remains unverified", formReady)
        } finally {
            compose.runOnIdle { browser?.stopLoading() }
        }
    }
}
