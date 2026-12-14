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
        if (!url.isHttps || url.host !in setOf("www.instagram.com", "instagram.com") || url.port != 443) throw AppError.PublicAccessBlocked("login-browser-origin")
    }
    private suspend fun evaluate(view: WebView, script: String): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result) }
    }
    suspend fun verify(view: WebView, expectedId: String): SessionApi.Profile = withTimeout(20_000) {
        checkOrigin(view)
        require(expectedId.matches(Regex("[0-9]+")))
        val key = "__aumakua_login_" + java.util.UUID.randomUUID().toString().replace("-", "")
        try {
            evaluate(view, """(function(){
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
                        'X-IG-App-ID':'936619743392459', 'X-ASBD-ID':'129477'};
                    const csrf = document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                    if (csrf) headers['X-CSRFToken'] = csrf[1];
                    const options = {credentials:'same-origin', redirect:'error', headers:headers};
                    // Use the authenticated WEB edit-form endpoint, not the mobile
                    // current_user route which may reject a valid web session.
                    let r = await boundedFetch('/api/v1/accounts/edit/web_form_data/', options);
                    if (r.status === 404 || r.status === 405) {
                        r = await boundedFetch('/api/v1/accounts/current_user/?edit=true', options);
                    }
                    let text = await r.text();
                    let authenticatedUsername = null;
                    if (r.ok && text.length <= 1048576) {
                        let data; try { data = JSON.parse(text); } catch (_) {}
                        const form = data && data.form_data;
                        const id = form && (form.pk || form.id || form.user_id || data.user_id);
                        if (form && !data.errors && !data.challenge && data.status !== 'fail' &&
                            !/login_required|challenge_required|rate|please wait/i.test(data.message || '') &&
                            /^[A-Za-z0-9_.]{1,30}$/.test(form.username || '') && !/^[0-9]+$/.test(String(id || ''))) {
                            // The authenticated form proves the acting username. Public
                            // metadata only supplies its numeric id; a cookie alone never
                            // proves identity, nor does an arbitrary profile lookup.
                            authenticatedUsername = form.username;
                            r = await boundedFetch('/api/v1/users/web_profile_info/?username=' + encodeURIComponent(authenticatedUsername), options);
                            text = await r.text();
                        }
                    }
                    window[key] = JSON.stringify({status:r.status, body:text.length <= 1048576 ? text : '', authenticatedUsername});

                })().catch(() => { window[key] = JSON.stringify({status:0,body:''}); });
                return true;
            })()""".trimIndent())
            while (true) {
                checkOrigin(view)
                val raw = evaluate(view, "window['$key']")
                val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                if (decoded != null) {
                    val envelope = JSONObject(decoded)
                    if (envelope.optString("stage") == "tokens") throw AppError.PublicAccessBlocked("login-browser-tokens-missing")
                    val status = envelope.optInt("status")
                    if (status == 0) throw AppError.Network
                    val profile = LoginIdentity.parse(status, envelope.optString("body"), expectedId)
                    if (!envelope.isNull("authenticatedUsername") && !profile.username.equals(
                            envelope.getString("authenticatedUsername"), true)) throw AppError.LoginRequired
                    return@withTimeout profile
                }
                delay(250)
            }
            @Suppress("UNREACHABLE_CODE")
            throw AppError.Network
        } finally {
            if (view.url?.toHttpUrlOrNull()?.host in setOf("www.instagram.com", "instagram.com"))
                runCatching { view.evaluateJavascript("delete window['$key']", null) }
        }
    }
}
