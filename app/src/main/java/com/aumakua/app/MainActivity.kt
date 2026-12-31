package com.aumakua.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.aumakua.app.core.LocaleHelper
import com.aumakua.app.engine.LinkParser
import com.aumakua.app.ui.nav.AumakuaAppUi
import com.aumakua.app.ui.theme.AumakuaTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** Holds a link received via ACTION_SEND until the Home screen consumes it. */
object SharedLinkHolder {
    val link = MutableStateFlow<String?>(null)
}

class MainActivity : ComponentActivity() {

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* no-op */ }

    override fun attachBaseContext(newBase: android.content.Context?) {
        val lang = com.aumakua.app.core.SettingsRepository(newBase!!).language
        super.attachBaseContext(LocaleHelper.wrap(newBase, lang))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        maybeRequestNotificationPermission()

        val container = (application as AumakuaApp).container
        setContent {
            val themeMode = remember { mutableStateOf(container.settings.themeMode) }
            AumakuaTheme(mode = themeMode.value) {
                val startRoute = remember { intent?.getStringExtra("route") ?: "home" }
                AumakuaAppUi(
                    container = container,
                    startRoute = startRoute,
                    onThemeChanged = { themeMode.value = it },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as AumakuaApp).container.homeStories.onEntry()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.dataString?.let { LinkParser.extractUrl(it) }?.let { SharedLinkHolder.link.value = it }
            return
        }
        if (intent?.action == Intent.ACTION_SEND &&
            intent.type?.startsWith("text/") == true
        ) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val url = LinkParser.extractUrl(text) ?: return
            SharedLinkHolder.link.value = url
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
