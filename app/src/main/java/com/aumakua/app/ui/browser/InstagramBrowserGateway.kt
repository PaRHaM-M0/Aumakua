package com.aumakua.app.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.webkit.*
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.ui.login.BrowserLoginVerifier
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Account GraphQL stays in Chromium, the same cookie store/UA used for official login.
 * No JS bridge, cookie/token export, story-viewer navigation, or fallback after a refusal.
 * All calls are serialized. A verified same-account/same-surface browser may be reused
 * for two minutes; refusals/timeouts/cancellation and logout discard it.
 */
class InstagramBrowserGateway(private val context: Context, private val session: SessionStore,
    private val createView: (Context) -> WebView = { WebView(it) },
    private val intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null) {
    private val mutex = Mutex()
    private data class Browser(val view: WebView, val saved: SessionStore.Session, val target: String, val verifiedAt: Long)
    private var browser: Browser? = null // main-thread confined, operations serialized by mutex
    private val searchGeneration = java.util.concurrent.atomic.AtomicLong()
    fun close() {
        android.os.Handler(Looper.getMainLooper()).post {
            if (!mutex.isLocked) { browser?.view?.destroy(); browser = null }
        }
    }

    fun graph(id: String, friendly: String?, variables: JSONObject, referer: String): JSONObject =
        request(id, friendly, variables, referer, null)

    /** Only reviewed, read-only same-origin account endpoints. Never arbitrary URLs. */
    fun get(path: String): JSONObject {
        require(allowedReadPath(path)) { "Unsupported account endpoint" }
        return request("00000", null, JSONObject(), "https://www.instagram.com/", path)
    }

    private fun request(id: String, friendly: String?, variables: JSONObject, referer: String, readPath: String?): JSONObject {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Browser media request must run off the UI thread" }
        val generation = if (friendly == "PolarisSearchBoxRefetchableQuery") searchGeneration.incrementAndGet() else null
        return runBlocking {
            mutex.withLock {
                if (generation != null && generation != searchGeneration.get()) throw CancellationException("Superseded search")
                session.assertRequestsAllowed()
                val saved = session.get() ?: throw AppError.LoginRequired
                try {
                    withContext(Dispatchers.Main) {
                        coroutineScope { execute(saved, id, friendly, variables, referer, readPath) }
                    }
                } catch (e: AppError) {
                    if (session.get()?.let { it.userId == saved.userId && it.cookies == saved.cookies } == true) session.recordRefusal(e)
                    throw e
                } catch (_: TimeoutCancellationException) { throw AppError.Network }
            }
        }
    }

    private suspend fun evaluate(view: WebView, script: String): String = suspendCancellableCoroutine { result ->
        view.evaluateJavascript(script) { if (result.isActive) result.resume(it) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun execute(saved: SessionStore.Session, id: String, friendly: String?, variables: JSONObject,
                                referer: String, readPath: String?): JSONObject {
        require(id.matches(Regex("[0-9]{5,30}")))
        require(friendly == null || friendly.matches(Regex("[A-Za-z0-9_]{1,150}")))
        val uri = referer.toHttpUrlOrNull()
        // Only a profile host page (or home); never open /stories/ to load modules and
        // accidentally mark stories seen. Unknown surfaces use the official home page.
        val username = uri?.takeIf { it.host == "www.instagram.com" }?.encodedPath?.trim('/')
            ?.takeIf { com.aumakua.app.engine.LinkParser.profileUsername("https://www.instagram.com/$it/") == it }
        val parsed = com.aumakua.app.engine.LinkParser.parse(referer)
        val target = when {
            username != null -> "https://www.instagram.com/$username/"
            uri?.host == "www.instagram.com" && parsed is com.aumakua.app.engine.LinkParser.Parsed.Post ->
                com.aumakua.app.engine.LinkParser.permalink(parsed.code, parsed.kind)
            else -> "https://www.instagram.com/"
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val existing = browser?.takeIf { it.saved == saved && it.target == target && now - it.verifiedAt < 120_000L }
        if (existing == null) { browser?.view?.destroy(); browser = null }
        val view = existing?.view ?: createView(context)
        var successful = false
        try {
            view.settings.apply {
                javaScriptEnabled = true; domStorageEnabled = true
                allowFileAccess = false; allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                saved.webUserAgent?.let { userAgentString = it }
                mediaPlaybackRequiresUserGesture = true
                blockNetworkImage = true
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
            if (existing == null) coroutineScope {
                suspendCancellableCoroutine<Unit> { loaded ->
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? = intercept?.invoke(request)
                        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url.toString().toHttpUrlOrNull()
                            if (!request.isForMainFrame) return false
                            val official = url?.isHttps == true && url.host == "www.instagram.com" && url.port == 443
                            if (!official || url!!.encodedPath.startsWith("/accounts/login") || url.encodedPath.startsWith("/challenge") ||
                                url.encodedPath.startsWith("/accounts/consent") || url.encodedPath.startsWith("/stories")) {
                                if (loaded.isActive) loaded.resumeWithException(if (url?.encodedPath?.startsWith("/challenge") == true) AppError.Challenge else AppError.LoginRequired)
                                return true
                            }
                            return false
                        }
                        override fun onPageFinished(v: WebView, url: String?) {
                            val actual = url?.toHttpUrlOrNull()
                            if (actual?.host != "www.instagram.com" || !actual.isHttps) return
                            if (loaded.isActive) {
                                when {
                                    actual.encodedPath.startsWith("/accounts/login") -> loaded.resumeWithException(AppError.LoginRequired)
                                    actual.encodedPath.startsWith("/challenge") -> loaded.resumeWithException(AppError.Challenge)
                                    else -> loaded.resume(Unit)
                                }
                            }
                        }
                        override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame && loaded.isActive) loaded.resumeWithException(AppError.Network)
                        }
                        override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame && loaded.isActive && response.statusCode == 429)
                                loaded.resumeWithException(AppError.RateLimited)
                        }
                    }
                    view.loadUrl(target)
                }
            }
            // An id-keyed public profile response is not an acting-viewer identity proof.
            if (existing == null) BrowserLoginVerifier.verify(view, saved.userId)
            ensureSameSession(saved)
            val key = "__aumakua_media_" + java.util.UUID.randomUUID().toString().replace("-", "")
            val operation = JSONObject().put("id", id).put("name", friendly ?: JSONObject.NULL).put("variables", variables).put("readPath", readPath ?: JSONObject.NULL)
            val quoted = JSONObject.quote(operation.toString())
            evaluate(view, """(function(){
                const key='$key', input=JSON.parse($quoted); window[key]=null;
                (async()=>{
                    if (input.readPath) {
                        const headers={'Accept':'application/json','X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'};
                        const csrf=document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                        if(csrf) headers['X-CSRFToken']=csrf[1];
                        const response=await fetch(input.readPath,{credentials:'same-origin',redirect:'error',headers});
                        const text=await response.text();
                        window[key]=JSON.stringify({status:response.status,body:text.length<=4194304?text:''});
                        return;
                    }
                    const vars=input.variables, prefix='__relay_internal__pv__';
                    let doc=input.id;
                    if(input.name && typeof window.require==='function') {
                        try {
                            const names=[input.name];
                            if(input.name==='ProfileStoryHighlightsTrayContentQuery_connection') names.push('PolarisProfileStoryHighlightsTrayContentQuery');
                            let params=null;
                            for(const name of names) { try { params=window.require(name+'.graphql').params; if(params) break; } catch(_) {} }
                            if(!params) throw new Error('module missing');
                            if(/^[0-9]{5,30}${'$'}/.test(String(params.id))) {
                                const provided={}; let complete=true;
                                for(const [name, provider] of Object.entries(params.providedVariables||{})) {
                                    try { provided[name]=provider.get(); } catch(_) { complete=false; }
                                }
                                if(complete) {
                                    doc=String(params.id);
                                    for(const name of Object.keys(vars)) if(name.startsWith(prefix) && !(name in provided)) delete vars[name];
                                    for(const [name,value] of Object.entries(provided)) vars[name]=value;
                                }
                            }
                        } catch(_) { /* module not loaded: keep the complete pinned contract */ }
                    }
                    const moduleValue=name=>{try{return window.require(name);}catch(_){return null;}};
                    const tokenFrom=(html,name)=>{
                        const match=html.match(new RegExp('"'+name+'",\\[\\],\\{[^{}]*"token":"([^"\\n]+)"'));
                        return match?match[1]:null;
                    };
                    const html=document.documentElement.innerHTML;
                    const dtsgModule=moduleValue('DTSGInitialData'), lsdModule=moduleValue('LSD'), userModule=moduleValue('CurrentUserInitialData');
                    const actorMatch=html.match(/"IG_USER_EIMU"\s*:\s*"?([0-9]+)/);
                    let dtsg=(dtsgModule && dtsgModule.token) || tokenFrom(html,'DTSGInitialData');
                    const lsd=(lsdModule && lsdModule.token) || tokenFrom(html,'LSD');
                    const actor=(userModule && userModule.IG_USER_EIMU) || (actorMatch && actorMatch[1]);
                    // A mobile profile may omit Relay bootstrap modules. One plain HTML
                    // fetch of official home may provide DTSG; no inbox or story viewer.
                    if(!dtsg) {
                        const controller=new AbortController();
                        try {
                            const home=await fetch('/',{credentials:'same-origin',redirect:'error',signal:controller.signal});
                            const text=await home.text();
                            if(!home.ok) {window[key]=JSON.stringify({status:home.status,body:''});return;}
                            if(text.length<=20971520) dtsg=tokenFrom(text,'DTSGInitialData');
                        } finally {  }
                    }
                    if(!dtsg) { window[key]=JSON.stringify({stage:'browser-operation-dtsg-missing'});return; }
                    // DTSG is required for these same-origin operations; optional desktop
                    // LSD/actor fields must not make an otherwise verified mobile session fail.
                    const headers={'Accept':'application/json','Content-Type':'application/x-www-form-urlencoded',
                        'X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'};
                    if(input.name) headers['X-FB-Friendly-Name']=input.name;
                    if(lsd) headers['X-FB-LSD']=lsd;
                    const csrf=document.cookie.match(/(?:^|;\s*)csrftoken=([^;]+)/);
                    if(csrf) headers['X-CSRFToken']=csrf[1];
                    const form=new URLSearchParams({doc_id:doc,variables:JSON.stringify(vars),
                        fb_dtsg:dtsg,fb_api_caller_class:'RelayModern',server_timestamps:'true'});
                    if(lsd) form.set('lsd',lsd);
                    if(actor && /^[0-9]+${'$'}/.test(String(actor))) form.set('av',String(actor));
                    if(input.name) form.set('fb_api_req_friendly_name',input.name);
                    const controller=new AbortController();
                    try {
                        const response=await fetch('/api/graphql',{method:'POST',headers,body:form.toString(),
                            credentials:'same-origin',redirect:'error',signal:controller.signal});
                        const text=await response.text();
                        window[key]=JSON.stringify({status:response.status,body:text.length<=4194304?text:''});
                    } finally {  }
                })().catch(()=>{window[key]=JSON.stringify({stage:'browser-operation-network'});});
            })()""".trimIndent())
            while (true) {
                ensureSameSession(saved)
                val current = view.url?.toHttpUrlOrNull()
                if (current?.host != "www.instagram.com" || !current.isHttps) throw AppError.LoginRequired
                val raw = evaluate(view, "window['$key']")
                val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                if (decoded != null) {
                    evaluate(view, "delete window['$key']")
                    val envelope = JSONObject(decoded)
                    if (envelope.has("stage")) throw AppError.PublicAccessBlocked(envelope.getString("stage"))
                    return classify(envelope.optInt("status"), envelope.optString("body")).also { successful = true }
                }
                delay(100)
            }
        } finally {
            if (successful) browser = Browser(view, saved, target, existing?.verifiedAt ?: android.os.SystemClock.elapsedRealtime())
            else {
                view.stopLoading(); view.webViewClient = WebViewClient(); view.destroy()
                if (browser?.view === view) browser = null
            }
        }
    }

    private fun ensureSameSession(expected: SessionStore.Session) {
        session.assertRequestsAllowed()
        val now = session.get()
        if (now?.userId != expected.userId || now.cookies != expected.cookies) throw AppError.LoginRequired
    }

    companion object {
        internal fun allowedReadPath(path: String): Boolean {
            val url = ("https://www.instagram.com" + path).toHttpUrlOrNull() ?: return false
            if (!path.startsWith("/api/v1/") || url.host != "www.instagram.com" || url.fragment != null) return false
            return url.encodedPath in setOf("/api/v1/feed/reels_tray/", "/api/v1/users/web_profile_info/", "/api/v1/collections/list/", "/api/v1/feed/saved/posts/") ||
                url.encodedPath.matches(Regex("/api/v1/feed/user/[1-9][0-9]{0,23}/")) ||
                url.encodedPath.matches(Regex("/api/v1/feed/collection/[1-9][0-9]{0,30}/"))
        }
        internal fun classify(status: Int, body: String): JSONObject {
            if (status == 429) throw AppError.RateLimited
            if (status == 401 || status in 300..399) throw AppError.LoginRequired
            val root = runCatching { JSONObject(body.removePrefix("for (;;);")) }.getOrNull()
                ?: throw AppError.PublicAccessBlocked("browser-operation-non-json")
            val message = root.optString("message")
            if (root.has("challenge") || message.contains("challenge_required") || message.contains("checkpoint_required")) throw AppError.Challenge
            val errors = root.optJSONArray("errors")
            if (errors != null && (0 until errors.length()).any {
                    val error = errors.optJSONObject(it)
                    error?.optInt("code") == 1675004 || error?.optJSONObject("extensions")?.optInt("code") == 1675004
                }) throw AppError.RateLimited
            if (message.contains("login_required")) throw AppError.LoginRequired
            if (status !in 200..299) throw AppError.PublicAccessBlocked("browser-operation-http-$status")
            if (root.optString("status") == "fail" || errors != null && errors.length() > 0)
                throw AppError.PublicAccessBlocked("browser-operation-graphql-rejected")
            return root
        }
    }
}
