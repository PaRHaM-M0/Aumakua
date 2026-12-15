package com.aumakua.app.engine

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecentJsonPagesTest {
    @Test fun `pages expire and callers cannot mutate the cached copy`() {
        var now = 100L
        val pages = RecentJsonPages({ now }, ttlMillis = 100)
        val original = JSONObject().put("items", 12)
        pages.put("123:first", original)
        original.put("items", 999)
        pages.get("123:first")!!.put("items", 0)
        assertEquals(12, pages.get("123:first")!!.getInt("items"))
        now = 200
        assertNull(pages.get("123:first"))
    }
    @Test fun `oversized pages are not retained and clear forgets old pages`() {
        val pages = RecentJsonPages()
        pages.put("huge", JSONObject().put("value", "x".repeat(256_001)))
        assertNull(pages.get("huge"))
        pages.put("ok", JSONObject())
        pages.clear()
        assertNull(pages.get("ok"))
    }
}
