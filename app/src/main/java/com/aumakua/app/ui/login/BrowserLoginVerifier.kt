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
        val url = view.url?.toHttpUrlOrNull() ?: throw AppError.PublicAccessBlocked("login-browser-origin-missing")
        if (!url.isHttps || (url.host != "www.instagram.com" && url.host != "instagram.com") || url.port != 443)
            throw AppError.PublicAccessBlocked("login-browser-origin")
    }
    private suspend fun evaluate(view: WebView, script: String): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result) }
    }

    /** The fetch follows redirects and reports the final URL: Instagram answers an
     * expired session with a302 into /accounts/login/, which `redirect:'error'`
     * turned into a transport error — and a transport error is retryable, so the
     * verify loop never ended. Classification now happens on (status, finalUrl,
     * body) inside LoginIdentity, which maps login/challenge redirects to their
     * honest, attempt-stopping errors. */
    private fun script(key: String): String = """(function(){
        const key = '$key'; window[key] = null;
        (async () => {
            const boundedFetch = async (url, options) => {
                const controller = new AbortController();
                const timer = setTimeout(() => controller.abort(), 7000);
                try { return await fetch(url, Object.assign({}, options, {signal:controller.signal})); }
                finally { clearTimeout(timer); }
            };
            // Verify the acting viewer, not a profile query keyed by a cookie ID.
            // Public profile data can exist even when the browser is signed out.
            const headers = {'Accept':'application/json','X-Requested-With':'XMLHttpRequest',
                'X-IG-App-ID':'936619743392459'};
            const csrf = document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
            if (csrf) headers['X-CSRFToken'] = csrf[1];
            let r = await boundedFetch('/api/v1/accounts/current_user/?edit=true',
                {credentials:'same-origin', redirect:'follow', headers:headers});
            // Only a definitively unsupported endpoint permits one alternative.
            // Never retry challenges, login errors, rate limits, or network errors.
            if (r.status === 404 || r.status === 405) {
                r = await boundedFetch('/api/v1/accounts/edit/web_form_data/',
                    {credentials:'same-origin', redirect:'follow', headers:headers});
            }
            const text = await r.text();
            window[key] = JSON.stringify({status:r.status, url:String(r.url || ''),
                body:text.length <= 1048576 ? text : ''});

        })().catch(() => { window[key] = JSON.stringify({status:0,url:'',body:''}); });
        return true;
    })()""".trimIndent()

    suspend fun verify(view: WebView, expectedId: String): SessionApi.Profile = withTimeout(20_000) {
        checkOrigin(view)
        require(expectedId.matches(Regex("[0-9]+")))
        val key = "__aumakua_login_" + java.util.UUID.randomUUID().toString().replace("-", "")
        var relocations = 0
        try {
            evaluate(view, script(key))
            while (true) {
                checkOrigin(view)
                // The script lives in the document it was injected into. The
                // login → feed navigation replaces that document mid-verify and
                // silently drops the pending envelope; detect the loss via
                // `typeof` and re-inject into the new document (bounded).
                val type = runCatching {
                    JSONTokener(evaluate(view, "typeof window['$key']")).nextValue() as? String
                }.getOrNull()
                if (type == "undefined") {
                    if (++relocations > 2) throw AppError.Network
                    evaluate(view, script(key))
                    continue
                }
                if (type == "string") {
                    val raw = evaluate(view, "window['$key']")
                    val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                    if (decoded != null) {
                        val envelope = JSONObject(decoded)
                        if (envelope.optString("stage") == "tokens") throw AppError.PublicAccessBlocked("login-browser-tokens-missing")
                        val status = envelope.optInt("status")
                        if (status == 0) throw AppError.Network
                        return@withTimeout LoginIdentity.parse(status, envelope.optString("body"),
                            expectedId, envelope.optString("url"))
                    }
                }
                delay(250)
            }
            @Suppress("UNREACHABLE_CODE")
            throw AppError.Network
        } finally {
            val host = view.url?.toHttpUrlOrNull()?.host
            if (host == "www.instagram.com" || host == "instagram.com")
                runCatching { view.evaluateJavascript("delete window['$key']", null) }
        }
    }
}
