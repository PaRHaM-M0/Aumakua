package com.aumakua.app.ui.login

import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Only aggregate public DOM geometry; never reads an input value, password,
 * cookie, HTML, token or network response. Page progress 100 is not form readiness.
 */
internal object LoginPageInspector {
    data class Snapshot(val textCharacters: Int, val visibleControls: Int, val visibleFrames: Int,
                        val usernameFields: Int = 0, val passwordFields: Int = 0) {
        val formReady: Boolean get() = usernameFields > 0 && passwordFields > 0
        val blank: Boolean get() = textCharacters < 20 && visibleControls == 0 && visibleFrames == 0
    }
    suspend fun inspect(view: WebView): Snapshot? = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript("""(function(){
            const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';};
            return JSON.stringify({textCharacters:(document.body && document.body.innerText||'').trim().length,
                visibleControls:Array.from(document.querySelectorAll('input:not([type=hidden]),button')).filter(visible).length,
                visibleFrames:Array.from(document.querySelectorAll('iframe')).filter(visible).length,
                usernameFields:Array.from(document.querySelectorAll('input[name=username],input[autocomplete=username]')).filter(visible).length,
                passwordFields:Array.from(document.querySelectorAll('input[type=password]')).filter(visible).length});
        })()""".trimIndent()) { raw ->
            val snapshot = runCatching {
                val text = JSONTokener(raw).nextValue() as? String ?: return@runCatching null
                val json = JSONObject(text)
                Snapshot(json.getInt("textCharacters"), json.getInt("visibleControls"), json.getInt("visibleFrames"),
                    json.optInt("usernameFields"), json.optInt("passwordFields"))
            }.getOrNull()
            if (continuation.isActive) continuation.resume(snapshot)
        }
    }
}
