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
        if (origin == null || !origin.isHttps || origin.host !in setOf("www.instagram.com", "instagram.com") || origin.port != 443) {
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
            manager.getCookie("https://${origin.host}/").orEmpty())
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
                var fresh = com.aumakua.app.engine.LoginCookies.parse(manager.getCookie("https://${origin.host}/").orEmpty())
                if (!com.aumakua.app.engine.LoginCookies.ready(fresh) || fresh["ds_user_id"] != profile.id) throw AppError.LoginRequired
                if (fresh["sessionid"] != cookies["sessionid"]) {
                    val rotated = fresh["sessionid"]
                    val confirmed = BrowserLoginVerifier.verify(view, profile.id)
                    if (confirmed.username != profile.username) throw AppError.LoginRequired
                    fresh = com.aumakua.app.engine.LoginCookies.parse(manager.getCookie("https://${origin.host}/").orEmpty())
                    if (fresh["sessionid"] != rotated || fresh["ds_user_id"] != profile.id) throw AppError.Network
                }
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

@Composable
fun LoginScreen(container: AppContainer, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    var showAccessChoice by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var launched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && !container.publicAccountMode()) showAccessChoice = true
        else done()
    }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            launcher.launch(android.content.Intent(context, InstagramLoginActivity::class.java))
        }
    }
    if (showAccessChoice) LoginAccessChoice(onUseAccount = {
        container.session.userId()?.let { container.settings.publicAccountUserId = it }
        showAccessChoice = false; done()
    }, onKeepGuest = { showAccessChoice = false; done() })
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
    onReady: () -> Unit = {},
    onFailureCode: (String) -> Unit = {},
) {
    val failureCodeCallback by androidx.compose.runtime.rememberUpdatedState(onFailureCode)
    val readyCallback by androidx.compose.runtime.rememberUpdatedState(onReady)
    val currentOnDetected by androidx.compose.runtime.rememberUpdatedState(onSessionDetected)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var navigating by remember { mutableStateOf(true) }
    val loadingCallback by androidx.compose.runtime.rememberUpdatedState(onLoading)
    val errorCallback by androidx.compose.runtime.rememberUpdatedState(onError)
    val blankCallback by androidx.compose.runtime.rememberUpdatedState(onBlank)
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        // Progress=100 can be a permanently blank React shell. Inspect actual controls
        // even if page-finished never arrives; never reload a credential form automatically.
        repeat(10) { attempt ->
            kotlinx.coroutines.delay(3_000)
            val origin = view.url?.toHttpUrlOrNull()
            if (origin?.host != "www.instagram.com") return@repeat
            val snapshot = kotlinx.coroutines.withTimeoutOrNull(1500) { LoginPageInspector.inspect(view) }
            val sessionReady = com.aumakua.app.engine.LoginCookies.ready(com.aumakua.app.engine.LoginCookies.parse(
                CookieManager.getInstance().getCookie("https://www.instagram.com/").orEmpty()))
            if (snapshot?.formReady == true || sessionReady) {
                navigating = false; loadingCallback(false); readyCallback()
                return@LaunchedEffect
            }
            if (attempt >= 4 && snapshot?.blank == true) blankCallback()
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(webView, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                val allowed = webView?.url?.toHttpUrlOrNull()?.let(com.aumakua.app.engine.Http::canSendSessionCookies) == true
                if (allowed && !navigating) webView?.let { currentOnDetected(it) }
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            LoginWebViews.create(context, desktopMode,
                onLoading = { navigating = it; loadingCallback(it) }, onError = { navigating = false; errorCallback() },
                onSessionDetected = { currentOnDetected(it) }, onFailureCode = { failureCodeCallback(it) }).also {
                    webView = it; onViewCreated(it)
                }
        },
        onRelease = { view -> onViewCreated(null); webView = null; view.stopLoading(); view.destroy() },
    )
}
