package com.aumakua.app.ui.login

import android.annotation.SuppressLint
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aumakua.app.R
import com.aumakua.app.core.AppError
import com.aumakua.app.data.session.SessionStore
import com.aumakua.app.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Instagram login through the official login page inside a WebView.
 * The app never handles the password: it only reads the session cookies the
 * official page sets, stores them encrypted and verifies them immediately.
 */
class LoginViewModel(private val container: AppContainer) : ViewModel() {

    sealed class State {
        data object Idle : State()
        data object Verifying : State()
        data class Success(val username: String) : State()
        data class Failed(val error: AppError) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    val loggedInUsername = MutableStateFlow(container.session.username())

    private suspend fun saveSession(value: SessionStore.Session) = withContext(Dispatchers.IO) {
        container.session.save(value)
    }

    private val attempts = LoginAttemptGate()

    /** Detect SPA cookie changes too, but never repeatedly retry a rejected candidate. */
    fun onCookiesDetected(view: WebView, retry: Boolean = false) {
        if (_state.value is State.Verifying || _state.value is State.Success) return
        val origin = view.url?.toHttpUrlOrNull()
        // Post-login landings are observed on both the apex and the www host;
        // requiring exactly www.instagram.com made a valid session invisible.
        if (origin == null || !origin.isHttps || origin.port != 443 ||
            (origin.host != "www.instagram.com" && origin.host != "instagram.com")
        ) {
            // Continue on a Facebook step or a not-yet-loaded browser must not
            // look like a dead button. It must not capture that origin's cookies.
            if (retry) _state.value = State.Failed(AppError.LoginRequired)
            return
        }
        if (origin.encodedPath.startsWith("/challenge") || origin.encodedPath.startsWith("/accounts/suspended")) {
            if (retry) _state.value = State.Failed(AppError.Challenge)
            return
        }
        val manager = CookieManager.getInstance()
        val cookies = com.aumakua.app.engine.LoginCookies.parse(
            manager.getCookie("https://www.instagram.com/").orEmpty())
        if (!com.aumakua.app.engine.LoginCookies.ready(cookies)) {
            if (retry) _state.value = State.Failed(AppError.LoginRequired)
            return
        }
        val identityCookies = cookies.filterKeys { it in setOf("sessionid", "ds_user_id", "csrftoken") }
        when (attempts.acquire(identityCookies, android.os.SystemClock.elapsedRealtime(), retry)) {
            LoginAttemptGate.Decision.STOP -> return
            LoginAttemptGate.Decision.WAIT -> {
                if (retry) _state.value = State.Failed(AppError.RateLimited)
                return
            }
            LoginAttemptGate.Decision.ALLOW -> Unit
        }
        manager.flush()
        _state.value = State.Verifying
        viewModelScope.launch {
            try {
                val profile = BrowserLoginVerifier.verify(view, cookies.getValue("ds_user_id"))
                val fresh = com.aumakua.app.engine.LoginCookies.parse(manager.getCookie("https://www.instagram.com/").orEmpty())
                if (fresh["sessionid"] != cookies["sessionid"] || fresh["ds_user_id"] != profile.id) throw AppError.LoginRequired
                saveSession(SessionStore.Session(profile.username, profile.id, fresh, view.settings.userAgentString))
                if (container.settings.publicAccountUserId != profile.id) container.settings.publicAccountUserId = null
                loggedInUsername.value = profile.username
                _state.value = State.Success(profile.username)
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) { _state.value = State.Failed(AppError.Network) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (t: Throwable) {
                // Do not erase an existing verified session because a new candidate failed.
                val error = AppError.fromThrowable(t)
                if (error is AppError.RateLimited || error is AppError.Challenge || error is AppError.LoginRequired)
                    attempts.refused(error is AppError.RateLimited, android.os.SystemClock.elapsedRealtime())
                _state.value = State.Failed(error)
            }
        }
    }

    fun logout() {
        viewModelScope.launch(Dispatchers.IO) {
            // Best-effort server-side logout, then wipe local state.
            runCatching {
                val cookies = container.session.cookieHeader() ?: return@runCatching
                val csrf = container.session.get()?.cookies?.get("csrftoken") ?: return@runCatching
                okhttp3.Request.Builder()
                    .url("https://www.instagram.com/accounts/logout/")
                    .header("Cookie", cookies)
                    .header("X-CSRFToken", csrf)
                    .header("User-Agent", com.aumakua.app.engine.Http.WEB_USER_AGENT)
                    .post(okhttp3.RequestBody.create(null, ByteArray(0)))
                    .build()
                    .let { com.aumakua.app.engine.Http.execute(it) }
                    .close()
            }
            container.settings.publicAccountUserId = null
            container.session.clear()
            runCatching { CookieManager.getInstance().removeAllCookies(null) }
            loggedInUsername.value = null
            _state.value = State.Idle
        }
    }

    fun resetError() {
        if (_state.value is State.Failed) _state.value = State.Idle
    }

    companion object {
        fun factory(container: AppContainer) = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LoginViewModel(container) as T
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    container: AppContainer,
    onDone: () -> Unit,
) {
    val vm: LoginViewModel = viewModel(factory = LoginViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var loginView by remember { mutableStateOf<WebView?>(null) }
    var pageBusy by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf(false) }
    var pageBlank by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    LaunchedEffect(pageBusy) {
        if (pageBusy) {
            kotlinx.coroutines.delay(45_000)
            pageBusy = false; pageError = true
        }
    }
    com.aumakua.app.ui.components.PageReloadEffect(pageBusy || state is LoginViewModel.State.Verifying) {
        pageError = false; loginView?.reload()
    }

    fun goBack() { if (loginView?.canGoBack() == true) loginView?.goBack() else onDone() }
    // Query live history at the gesture, including SPA pushState without a page reload.
    androidx.activity.compose.BackHandler(enabled = loginView != null) { goBack() }

    var showAccessChoice by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state is LoginViewModel.State.Success) {
            if (container.publicAccountMode()) onDone() else showAccessChoice = true
        }
    }
    if (showAccessChoice) LoginAccessChoice(
        onUseAccount = {
            container.session.userId()?.let { container.settings.publicAccountUserId = it }
            showAccessChoice = false; onDone()
        },
        onKeepGuest = { showAccessChoice = false; onDone() },
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.login_title)) },
                actions = {
                    TextButton(onClick = { loginView?.let { vm.onCookiesDetected(it, retry = true) } },
                        enabled = loginView != null && !pageBusy && !pageBlank && !pageError && state !is LoginViewModel.State.Verifying) {
                        Text(stringResource(R.string.login_continue))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::goBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.login_risk_warning), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            when (val s = state) {
                is LoginViewModel.State.Failed -> {
                    Text(
                        stringResource(
                            when (s.error.messageKey) {
                                "login_challenge" -> R.string.login_challenge
                                "err_rate_limited" -> R.string.err_rate_limited
                                "error_network" -> R.string.error_network
                                else -> R.string.login_failed
                            },
                        ),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    com.aumakua.app.ui.components.ReloadButton(onClick = {
                        loginView?.reload()
                    })
                    Spacer(Modifier.height(8.dp))
                }
                LoginViewModel.State.Verifying -> {
                    CircularProgressIndicator(Modifier.padding(8.dp))
                    Text(
                        stringResource(R.string.login_verifying),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                else -> Unit
            }

            if (pageBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (pageBlank) {
                Text(stringResource(R.string.login_blank_page), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(12.dp))
                TextButton(onClick = { pageBlank = false; loginView?.reload() }) {
                    Text(stringResource(R.string.retry))
                }
                TextButton(onClick = { pageBlank = false; desktopMode = !desktopMode }) {
                    Text(stringResource(if (desktopMode) R.string.login_mobile_page else R.string.login_desktop_page))
                }
            }
            if (pageError) Text(stringResource(R.string.error_network), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(8.dp))
            androidx.compose.runtime.key(desktopMode) {
                InstagramLoginWebView(
                    desktopMode = desktopMode,
                    onBlank = { pageBlank = true; pageBusy = false },
                    onLoading = { pageBusy = it; if (it) { pageError = false; pageBlank = false } },
                    onError = { pageError = true; pageBusy = false },
                    onSessionDetected = { vm.onCookiesDetected(it) },
                    onViewCreated = { loginView = it },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun InstagramLoginWebView(
    desktopMode: Boolean,
    onBlank: () -> Unit,
    onLoading: (Boolean) -> Unit,
    onError: () -> Unit,
    onSessionDetected: (WebView) -> Unit,
    onViewCreated: (WebView?) -> Unit,
    modifier: Modifier = Modifier,
    onFailureCode: (String) -> Unit = {},
) {
    val currentOnDetected by androidx.compose.runtime.rememberUpdatedState(onSessionDetected)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var navigating by remember { mutableStateOf(true) }
    val loadingCallback by androidx.compose.runtime.rememberUpdatedState(onLoading)
    val errorCallback by androidx.compose.runtime.rememberUpdatedState(onError)
    val blankCallback by androidx.compose.runtime.rememberUpdatedState(onBlank)
    val failureCodeCallback by androidx.compose.runtime.rememberUpdatedState(onFailureCode)
    LaunchedEffect(webView, navigating) {
        val view = webView ?: return@LaunchedEffect
        if (!navigating) {
            // DOM can mount after onPageFinished/progress=100. Give it time,
            // then surface a blank shell instead of silently enabling Continue.
            kotlinx.coroutines.delay(12_000)
            if (view.url?.toHttpUrlOrNull()?.host == "www.instagram.com" &&
                LoginPageInspector.inspect(view)?.blank == true &&
                !com.aumakua.app.engine.LoginCookies.ready(com.aumakua.app.engine.LoginCookies.parse(
                    CookieManager.getInstance().getCookie("https://www.instagram.com/").orEmpty()))) blankCallback()
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(webView, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                // Detect from the cookie jar itself: the session is complete
                // while the page may still be settling (SPA navigation, a
                // post-login redirect), and gating on `navigating` or a single
                // exact host missed that window entirely.
                val view = webView
                if (view != null) {
                    val cookies = com.aumakua.app.engine.LoginCookies.parse(
                        CookieManager.getInstance().getCookie("https://www.instagram.com/").orEmpty())
                    val host = view.url?.toHttpUrlOrNull()?.host
                    if (com.aumakua.app.engine.LoginCookies.ready(cookies) &&
                        (host == "www.instagram.com" || host == "instagram.com")
                    ) currentOnDetected(view)
                }
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                // A WebView created without layout params is measured wrap-content
                // inside Compose's AndroidView: it then derives its own height from
                // the page, where Instagram's login screen sized by 100vh/100dvh
                // resolves to 0 and lays the whole form into a 0px box — logo only,
                // then a black shell. Pin the view to the space the Modifier already
                // reserved so the viewport has a real height.
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Install Chromium's normal JS dialog/progress handling, rather
                // than silently discarding window.alert/confirm from login pages.
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, progress: Int) {
                        if (progress == 100) { navigating = false; loadingCallback(false) }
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
                        navigating = true
                        loadingCallback(true)
                    }
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                        if (request?.isForMainFrame == true) {
                            failureCodeCallback("network:${error?.errorCode}")
                            navigating = false
                            errorCallback()
                        }
                    }
                    override fun onReceivedSslError(view: WebView?, handler: android.webkit.SslErrorHandler?, error: android.net.http.SslError?) {
                        // Never proceed through certificate failures to make login appear to work.
                        handler?.cancel()
                        // A rejected image/subresource is not a failed main document.
                        if (error?.url == view?.url) {
                            failureCodeCallback("tls:${error?.primaryError}")
                            navigating = false
                            errorCallback()
                        }
                    }
                    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: android.webkit.WebResourceResponse?) {
                        if (request?.isForMainFrame == true) {
                            failureCodeCallback("http:${response?.statusCode}")
                            navigating = false
                            errorCallback()
                        }
                    }
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        navigating = false
                        loadingCallback(false)
                        val cookies = CookieManager.getInstance()
                            .getCookie("https://www.instagram.com/") ?: ""
                        val originAllowed = url?.toHttpUrlOrNull()?.let(com.aumakua.app.engine.Http::canSendSessionCookies) == true
                        if (originAllowed && com.aumakua.app.engine.LoginCookies.ready(
                                com.aumakua.app.engine.LoginCookies.parse(cookies))) {
                            view?.let { currentOnDetected(it) }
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
                webView = this
                onViewCreated(this)
                loadUrl("https://www.instagram.com/accounts/login/")
            }
        },
        onRelease = { view -> onViewCreated(null); webView = null; view.stopLoading(); view.destroy() },
    )
}
