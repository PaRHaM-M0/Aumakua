package com.aumakua.app.ui.login

import android.webkit.WebView
import com.aumakua.app.core.AppError
import com.aumakua.app.engine.LoginIdentity
import com.aumakua.app.engine.SessionApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Verify inside the login browser, not a different TLS/UA client. No JS bridge,
 * password access, arbitrary URL input, or exporting credentials through JS. */
internal object BrowserLoginVerifier {
    private fun checkOrigin(view: WebView) {
        val url = view.url?.toHttpUrlOrNull() ?: throw AppError.LoginRequired
        if (!url.isHttps || url.host != "www.instagram.com" || url.port != 443) throw AppError.LoginRequired
    }
    private suspend fun evaluate(view: WebView, script: String): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result) }
    }
    suspend fun verify(view: WebView, expectedId: String): SessionApi.Profile = withTimeout(20_000) {
        checkOrigin(view)
        val key = "__aumakua_login_" + java.util.UUID.randomUUID().toString().replace("-", "")
        try {
            evaluate(view, """(function(){
                const key = '$key'; window[key] = null;
                fetch('/api/v1/accounts/current_user/?edit=true', {
                    credentials:'same-origin', redirect:'error',
                    headers:{'Accept':'application/json','X-Requested-With':'XMLHttpRequest','X-IG-App-ID':'936619743392459'}
                }).then(async r => {
                    const text = await r.text();
                    window[key] = JSON.stringify({status:r.status, body:text.length <= 1048576 ? text : ''});
                }).catch(() => { window[key] = JSON.stringify({status:0,body:''}); });
                return true;
            })()""".trimIndent())
            while (true) {
                checkOrigin(view)
                val raw = evaluate(view, "window['$key']")
                val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                if (decoded != null) {
                    val envelope = JSONObject(decoded)
                    val status = envelope.optInt("status")
                    if (status == 0) throw AppError.Network
                    return@withTimeout LoginIdentity.parse(status, envelope.optString("body"), expectedId)
                }
                delay(250)
            }
            @Suppress("UNREACHABLE_CODE")
            throw AppError.Network
        } finally {
            if (view.url?.toHttpUrlOrNull()?.host == "www.instagram.com")
                runCatching { view.evaluateJavascript("delete window['$key']", null) }
        }
    }
}
