package com.aumakua.app.engine

import java.security.MessageDigest
import java.util.Locale

/** Short, owner-first names. No timestamps or repeated provider IDs in every component.
 * MediaStore resolves same-name exports; ZIP entries keep Packagers' matching numbering. */
object DownloadNames {
    private fun component(text: String, limit: Int): String = text
        .replace(Regex("[\\p{Cntrl}\\p{Cf}/\\\\:*?\"<>|\\s]+"), "_")
        .trim('_', '.', ' ', '@').take(limit)

    private fun identity(id: String?, downloadedAt: Long): String {
        val raw = id.orEmpty().ifBlank { downloadedAt.toString() }
        return if (raw.matches(Regex("[A-Za-z0-9_-]{1,18}")) && !raw.startsWith("e1_")) raw
        else MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .take(5).joinToString("") { "%02x".format(it) }
    }

    fun root(kind: String, owner: String, id: String?, downloadedAt: Long): String {
        val service = component(kind, 20).ifBlank { "media" }
        val who = component(owner, 28).takeUnless {
            it.isBlank() || it == "null" || it == "unknown" || it == id || it.all(Char::isDigit)
        }
        return listOfNotNull(who?.takeUnless { it.equals(service, true) }, service,
            identity(id, downloadedAt)).joinToString("_")
    }

    @Suppress("UNUSED_PARAMETER")
    fun boardRoot(owner: String, board: String, id: String?, downloadedAt: Long): String =
        listOf(component(owner, 28), component(board, 48).ifBlank { "Pinterest_board" })
            .filter { it.isNotBlank() }.joinToString("_")

    /** Canonical content/page ID used for separate-file folders and ZIP entry folders. */
    fun pageId(post: PostInfo): String? = post.shortcode
        ?: post.items.firstOrNull()?.mediaId?.substringAfter(':')
        ?: post.mediaId?.substringAfter(':')

    fun media(kind: String, owner: String, id: String?, downloadedAt: Long, index: Int, extension: String): String {
        require(index > 0 && extension.matches(Regex("[A-Za-z0-9]{2,5}")))
        val slide = if (index == 1) "" else "_%02d".format(Locale.ROOT, index)
        return root(kind, owner, id, downloadedAt) + slide + ".$extension"
    }

    fun externalKind(link: ServiceLinks.Link): String = when {
        link.service == ServiceLinks.Service.YOUTUBE && java.net.URI(link.url).path.startsWith("/shorts/") -> "youtube-shorts"
        else -> link.service.name.lowercase(Locale.ROOT)
    }
}
