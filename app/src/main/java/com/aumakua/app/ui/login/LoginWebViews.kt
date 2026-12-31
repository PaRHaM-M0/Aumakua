package com.aumakua.app.ui.login

import android.content.Context
import android.webkit.*
import com.aumakua.app.engine.LoginCookies
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The native login activity and compatibility host use identical origin/cookie rules. */
internal object LoginWebViews {
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun create(context: Context, desktopMode: Boolean, onLoading: (Boolean) -> Unit,
               onError: () -> Unit, onSessionDetected: (WebView) -> Unit,
               onFailureCode: (String) -> Unit = {}): WebView {
        return WebView(context).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                if (android.os.Build.VERSION.SDK_INT >= 33) settings.isAlgorithmicDarkeningAllowed = false
                else settings.forceDark = android.webkit.WebSettings.FORCE_DARK_OFF
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Install Chromium's normal JS dialog/progress handling, rather
                // than silently discarding window.alert/confirm from login pages.
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, progress: Int) {
                        if (progress == 100) { onLoading(false) }
                    }
                }
                settings.userAgentString = LoginBrowserPolicy.mobileUserAgent(settings.userAgentString)
                if (desktopMode) {
                    val chromium = Regex("Chrome/[0-9.]+").find(settings.userAgentString)?.value ?: ""
                    settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chromium Safari/537.36"
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                }
                // Mobile mode retains the actual Chromium version, without embedded-only tokens.
                // Desktop mode is explicit;
                // verification/media will retain the exact chosen UA with the saved session.
                // Cookies must be readable for the session capture.
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {

                        onLoading(true)
                    }
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                        if (request?.isForMainFrame == true) {
                            onFailureCode("network:${error?.errorCode}")
                            onError()
                        }
                    }
                    override fun onReceivedSslError(view: WebView?, handler: android.webkit.SslErrorHandler?, error: android.net.http.SslError?) {
                        // Never proceed through certificate failures to make login appear to work.
                        handler?.cancel()
                        // A rejected image/subresource is not a failed main document.
                        if (error?.url == view?.url) {
                            onFailureCode("tls:${error?.primaryError}")
                            onError()
                        }
                    }
                    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: android.webkit.WebResourceResponse?) {
                        if (request?.isForMainFrame == true) {
                            onFailureCode("http:${response?.statusCode}")
                            onError()
                        }
                    }
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        onLoading(false)
                        val cookies = CookieManager.getInstance()
                            .getCookie("https://www.instagram.com/") ?: ""
                        val originAllowed = url?.toHttpUrlOrNull()?.let(com.aumakua.app.engine.Http::canSendSessionCookies) == true
                        if (originAllowed && com.aumakua.app.engine.LoginCookies.ready(
                                com.aumakua.app.engine.LoginCookies.parse(cookies))) {
                            view?.let { onSessionDetected(it) }
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        // Keep navigation inside the WebView for instagram.com.
                        val navigation = request ?: return true
                        return LoginBrowserPolicy.blocks(navigation.url.toString(), navigation.isForMainFrame)
                    }
                }
                loadUrl("https://www.instagram.com/accounts/login/")
            }
    }
}
