package com.aumakua.app.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** UTC download time, not guessed publication date. Shared by loose files and ZIP roots. */
object DownloadNames {
    private fun component(text: String, limit: Int): String = text
        .replace(Regex("[\\p{Cntrl}\\p{Cf}/\\\\:*?\"<>|\\s]+"), "_")
        .trim('_', '.', ' ', '@').take(limit).ifBlank { "unknown" }

    fun root(kind: String, owner: String, id: String?, downloadedAt: Long): String {
        val date = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(downloadedAt))
        return listOf(component(owner, 40), component(kind, 24), date, component(id.orEmpty(), 40)).joinToString("_")
    }

    fun boardRoot(owner: String, board: String, id: String?, downloadedAt: Long): String {
        val base = root("pinterest-board", owner, id, downloadedAt)
        val prefix = "${component(owner, 40)}_pinterest-board_"
        return prefix + component(board, 60) + "_" + base.removePrefix(prefix)
    }

    fun media(kind: String, owner: String, id: String?, downloadedAt: Long, index: Int, extension: String): String {
        require(index > 0 && extension.matches(Regex("[A-Za-z0-9]{2,5}")))
        return root(kind, owner, id, downloadedAt) + "_%02d.%s".format(Locale.ROOT, index, extension)
    }

    fun externalKind(link: ServiceLinks.Link): String = when {
        link.service == ServiceLinks.Service.YOUTUBE && java.net.URI(link.url).path.startsWith("/shorts/") -> "youtube-shorts"
        else -> link.service.name.lowercase(Locale.ROOT)
    }
}
