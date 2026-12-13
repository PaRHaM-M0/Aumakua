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
        if (!url.isHttps || url.host != "www.instagram.com" || url.port != 443) throw AppError.PublicAccessBlocked("login-browser-origin")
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
                    // A redirect or failed home bootstrap is not proof that the
                    // current-user identity endpoint is unavailable.
                    const boundedFetch = async (url, options) => {
                        const controller = new AbortController();
                        const timer = setTimeout(() => controller.abort(), 7000);
                        try { return await fetch(url, Object.assign({}, options, {signal:controller.signal})); }
                        finally { clearTimeout(timer); }
                    };
                    let html = '';
                    try {
                        const home = await boundedFetch('/', {credentials:'same-origin', redirect:'error'});
                        if (home.status === 429) {
                            window[key] = JSON.stringify({status:429, body:''}); return;
                        }
                        if (home.ok) html = await home.text();
                    } catch (_) { /* try the identity endpoint in this same browser */ }
                    if (html.length > 20 * 1024 * 1024) throw new Error('size');
                    const token = name => {
                        const m = html.match(new RegExp('"' + name + '",\\[\\],\\{[^{}]*"token":"([^"\\n]+)"'));
                        return m ? m[1] : null;
                    };
                    const dtsg = token('DTSGInitialData'), lsd = token('LSD');
                    const actor = html.match(/"IG_USER_EIMU"\s*:\s*"?([0-9]+)/);
                    if (!dtsg || !lsd || !actor) {
                        // Some valid mobile-web sessions omit Relay bootstrap tokens.
                        // Validate identity using the same browser/cookies, never cookie presence alone.
                        const headers = {'Accept':'application/json','X-Requested-With':'XMLHttpRequest',
                            'X-IG-App-ID':'936619743392459'};
                        const csrf = document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                        if (csrf) headers['X-CSRFToken'] = csrf[1];
                        const r = await boundedFetch('/api/v1/accounts/current_user/?edit=true',
                            {credentials:'same-origin', redirect:'error', headers:headers});
                        const text = await r.text();
                        window[key] = JSON.stringify({status:r.status,body:text.length <= 1048576 ? text : ''});
                        return;
                    }
                    const variables = {
                        id:'$expectedId', render_surface:'PROFILE', enable_integrity_filters:true,
                        __relay_internal__pv__PolarisCannesGuardianExperienceEnabledrelayprovider:true,
                        __relay_internal__pv__PolarisCASB976ProfileEnabledrelayprovider:false,
                        __relay_internal__pv__PolarisRepostsConsumptionEnabledrelayprovider:false,
                        __relay_internal__pv__PolarisWebSchoolsEnabledrelayprovider:false
                    };
                    const form = new URLSearchParams({doc_id:'27937681195819736', variables:JSON.stringify(variables),
                        server_timestamps:'true',fb_dtsg:dtsg,lsd:lsd,av:actor[1]});
                    const headers = {'Accept':'application/json','X-Requested-With':'XMLHttpRequest',
                        'X-IG-App-ID':'936619743392459','X-FB-LSD':lsd,'Content-Type':'application/x-www-form-urlencoded'};
                    const csrf = document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                    if (csrf) headers['X-CSRFToken'] = csrf[1];
                    const r = await boundedFetch('/api/graphql', {method:'POST',credentials:'same-origin',redirect:'error',headers:headers,body:form.toString()});
                    const text = await r.text();
                    window[key] = JSON.stringify({status:r.status, body:text.length <= 1048576 ? text : ''});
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
