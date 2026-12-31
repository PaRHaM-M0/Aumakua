package com.aumakua.app.engine

/** Successful public short-link resolutions only. No cookies, signed CDN links or failures.
 * Avoids resolving the same share link again for preview, thumbnail and download.
 */
internal class PublicRedirectCache(private val now: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = 300_000, private val capacity: Int = 64) {
    private val entries = object : LinkedHashMap<String, Pair<Long, String>>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>) = size > capacity
    }
    @Synchronized fun get(link: ServiceLinks.Link): String? {
        val entry = entries[link.url] ?: return null
        if (now() - entry.first !in 0 until ttlMillis) { entries.remove(link.url); return null }
        return entry.second
    }
    @Synchronized fun put(link: ServiceLinks.Link, target: String) {
        val parsed = ServiceLinks.parse(target)?.takeIf { it.service == link.service } ?: return
        val host = java.net.URI(parsed.url).host
        if (host in setOf("pin.it", "vm.tiktok.com", "vt.tiktok.com")) return
        entries[link.url] = now() to ServiceLinks.extractionUrl(parsed)
    }
}
