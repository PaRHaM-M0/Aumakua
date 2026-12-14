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
    data class Snapshot(val textCharacters: Int, val visibleControls: Int, val visibleFrames: Int, val controls: Int) {
        /** No visible control or frame means the sign-in form cannot be used:
         * either the shell never mounted (little text), or a form exists in the
         * DOM but every container is laid out at 0px by a zero-height viewport.
         * Text without any control stays non-blank — a security-check
         * interstitial must not be misclassified as an empty page. */
        val blank: Boolean get() = visibleControls == 0 && visibleFrames == 0 && (textCharacters < 20 || controls > 0)
    }
    suspend fun inspect(view: WebView): Snapshot? = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript("""(function(){
            const visible=e=>{const r=e.getBoundingClientRect(),s=getComputedStyle(e);return r.width>0&&r.height>0&&s.visibility!=='hidden'&&s.display!=='none';};
            const controls=Array.from(document.querySelectorAll('input:not([type=hidden]),button'));
            return JSON.stringify({textCharacters:(document.body && document.body.innerText||'').trim().length,
                visibleControls:controls.filter(visible).length,
                visibleFrames:Array.from(document.querySelectorAll('iframe')).filter(visible).length,
                controls:controls.length});
        })()""".trimIndent()) { raw ->
            val snapshot = runCatching {
                val text = JSONTokener(raw).nextValue() as? String ?: return@runCatching null
                val json = JSONObject(text)
                Snapshot(json.getInt("textCharacters"), json.getInt("visibleControls"),
                    json.getInt("visibleFrames"), json.getInt("controls"))
            }.getOrNull()
            if (continuation.isActive) continuation.resume(snapshot)
        }
    }
}
