package com.aumakua.app.engine

import java.net.URI

/** A CDN original is a candidate to REQUEST, never metadata proving availability.
 * The downloader must receive image bytes successfully, otherwise retain the
 * explicitly served renditions. No fabricated dimensions or original-quality label.
 */
object PinterestImageQuality {
    internal fun originalCandidate(url: String?): String? {
        val uri = runCatching { URI(url ?: return null) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host != "i.pinimg.com" || uri.userInfo != null ||
            uri.port != -1 || uri.rawQuery != null || uri.rawFragment != null) return null
        val match = Regex("^/(?:[0-9]{2,4}x(?:[0-9]{2,4})?(?:_RS)?)/([0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]{2}/[0-9a-f]{32}\\.(?:jpg|jpeg|png|webp|gif))$").matchEntire(uri.path) ?: return null
        return "https://i.pinimg.com/originals/${match.groupValues[1]}"
    }

    internal fun downloadCandidates(item: ExternalMedia): List<String> {
        val served = listOfNotNull(item.directUrl) + item.imageRenditions.map { it.url }
        if (item.isVideo) return served.distinct()
        // Already-served originals always win. One hash-preserving original request
        // may improve widget/RSS photos; never enumerate extensions, hosts or IDs.
        val original = served.firstOrNull { runCatching { URI(it).path.startsWith("/originals/") }.getOrDefault(false) }
            ?: served.firstNotNullOfOrNull(::originalCandidate)
        return (listOfNotNull(original) + served).distinct()
    }
}
