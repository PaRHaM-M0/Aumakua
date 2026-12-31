package com.aumakua.app.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aumakua.app.MainActivity

/** Never hand an Instagram link back to our own deep-link activity. */
object ExternalLinks {
    fun open(context: Context, url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme != "https" && uri.scheme != "http") return
        val view = Intent(Intent.ACTION_VIEW, uri)
        val host = uri.host.orEmpty().lowercase()
        val instagram = host == "instagram.com" || host.endsWith(".instagram.com")
        val official = view.cloneFilter().setPackage("com.instagram.android")
        val intent = if (instagram && official.resolveActivity(context.packageManager) != null) official
            else Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                arrayOf(ComponentName(context, MainActivity::class.java)))
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
