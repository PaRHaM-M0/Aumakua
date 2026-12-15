package com.aumakua.app.engine

import org.json.JSONObject

/** Short-lived successful feed pages. Never caches refusals or shares mutable JSON. */
internal class RecentJsonPages(private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = 60_000, private val capacity: Int = 32) {
    private val pages = object : LinkedHashMap<String, Pair<Long, String>>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>) = size > capacity
    }
    @Synchronized fun get(key: String): JSONObject? {
        val page = pages[key] ?: return null
        if (clock() - page.first !in 0 until ttlMillis) { pages.remove(key); return null }
        return JSONObject(page.second)
    }
    @Synchronized fun put(key: String, page: JSONObject) {
        val serialized = page.toString()
        if (serialized.length <= 256_000) pages[key] = clock() to serialized
    }
    @Synchronized fun clear() { pages.clear() }
}
