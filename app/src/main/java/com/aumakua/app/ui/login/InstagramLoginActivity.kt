package com.aumakua.app.ui.login

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.aumakua.app.AumakuaApp
import com.aumakua.app.R
import kotlinx.coroutines.*

/** Dedicated native window: login rendering is independent of Compose/glass layers.
 * Passwords stay in the official page; only a verified Instagram session is saved. */
class InstagramLoginActivity : ComponentActivity() {
    internal var browser: WebView? = null
        private set
    internal var lastFailureCode: String? = null
        private set
    private lateinit var vm: LoginViewModel
    private lateinit var frame: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var error: TextView
    private lateinit var retry: Button
    private lateinit var alternate: Button
    private var inspection: Job? = null
    private var desktop = false
    private var recovered = false

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val container = (application as AumakuaApp).container
        vm = ViewModelProvider(this, LoginViewModel.factory(container))[LoginViewModel::class.java]
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val bars = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout() or androidx.core.view.WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        val bar = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        bar.addView(Button(this).apply { text = "×"; contentDescription = getString(R.string.close); setOnClickListener { finish() } },
            LinearLayout.LayoutParams(dp(52), dp(48)))
        bar.addView(TextView(this).apply { text = getString(R.string.login_title); setTextColor(android.graphics.Color.BLACK) },
            LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(Button(this).apply {
            text = getString(R.string.login_continue)
            setOnClickListener { browser?.let { vm.onCookiesDetected(it, retry = true) } }
        })
        root.addView(bar)
        error = TextView(this).apply { setTextColor(android.graphics.Color.rgb(160, 0, 0)); visibility = View.GONE }
        root.addView(error)
        val recovery = LinearLayout(this)
        retry = Button(this).apply { text = getString(R.string.retry); visibility = View.GONE; setOnClickListener { openPage() } }
        alternate = Button(this).apply {
            text = getString(R.string.login_desktop_page); visibility = View.GONE
            setOnClickListener { desktop = !desktop; openPage() }
        }
        recovery.addView(retry); recovery.addView(alternate); root.addView(recovery)
        frame = FrameLayout(this)
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        progress = ProgressBar(this)
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val view = browser
                if (view?.canGoBack() == true) view.goBack() else finish()
            }
        })
        lifecycleScope.launch {
            vm.state.collect { state ->
                when (state) {
                    is LoginViewModel.State.Success -> { setResult(Activity.RESULT_OK); finish() }
                    is LoginViewModel.State.Failed -> showError(when (state.error) {
                        com.aumakua.app.core.AppError.Challenge -> R.string.login_challenge
                        com.aumakua.app.core.AppError.RateLimited -> R.string.err_rate_limited
                        else -> R.string.login_failed
                    })
                    LoginViewModel.State.Verifying -> progress.visibility = View.VISIBLE
                    else -> Unit
                }
            }
        }
        openPage()
    }

    private fun showError(message: Int) {
        progress.visibility = View.GONE
        error.setText(message); error.visibility = View.VISIBLE
        retry.visibility = View.VISIBLE; alternate.visibility = View.VISIBLE
    }

    private fun openPage() {
        inspection?.cancel()
        browser?.let { frame.removeView(it); it.stopLoading(); it.destroy() }
        error.visibility = View.GONE; retry.visibility = View.GONE; alternate.visibility = View.GONE
        lastFailureCode = null
        val view = LoginWebViews.create(this, desktop,
            onLoading = { progress.visibility = if (it) View.VISIBLE else View.GONE },
            onError = { showError(if (lastFailureCode == "http:429") R.string.err_rate_limited else R.string.error_network) },
            onSessionDetected = { vm.onCookiesDetected(it) },
            onFailureCode = { lastFailureCode = it })
        // Explicit software rendering avoids device-specific black hardware surfaces.
        // This login-only window does not need accelerated video or glass effects.
        view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        browser = view
        frame.removeAllViews()
        frame.addView(view, FrameLayout.LayoutParams(-1, -1))
        frame.addView(progress, FrameLayout.LayoutParams(dp(40), dp(40), android.view.Gravity.CENTER))
        progress.visibility = View.VISIBLE
        alternate.setText(if (desktop) R.string.login_mobile_page else R.string.login_desktop_page)
        inspection = lifecycleScope.launch {
            var blankSamples = 0
            while (isActive && browser === view) {
                delay(2000)
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) continue
                val snapshot = withTimeoutOrNull(1500) { LoginPageInspector.inspect(view) }
                vm.onCookiesDetected(view)
                if (snapshot?.formReady == true) {
                    progress.visibility = View.GONE
                    blankSamples = 0
                } else if (snapshot?.blank == true) {
                    blankSamples++
                    if (blankSamples >= 6 && lastFailureCode == null) {
                        if (!desktop && !recovered) {
                            recovered = true; desktop = true
                            // Do not cancel this coroutine in the middle of rebuilding the view.
                            view.post { if (!isFinishing && browser === view) openPage() }
                            return@launch
                        }
                        showError(R.string.login_blank_page)
                    }
                } else blankSamples = 0 // never reload a visible challenge/consent page
            }
        }
    }

    override fun onDestroy() {
        inspection?.cancel()
        browser?.let { frame.removeView(it); it.stopLoading(); it.destroy() }
        browser = null
        super.onDestroy()
    }
}
