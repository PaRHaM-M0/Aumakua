package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InstagramDiscoveryTest {
    @Test fun `search supports web wrapped users deduplicates and rejects invalid identities`() {
        val root = JSONObject("""{"users":[{"user":{"pk":"1","username":"apple","full_name":"Apple"}},
            {"user":{"pk":"1","username":"apple"}}, {"pk":"2","username":"appl"},
            {"user":{"pk":"3","username":"../bad"}}]}""")
        assertEquals(listOf("apple", "appl"), InstagramDiscovery.search(root).map { it.username })
    }
    @Test fun `tray is chronological rather than supplied relevance order and skips non-user cards`() {
        val root = JSONObject("""{"tray":[{"user":{"pk":"1","username":"older"},"latest_reel_media":10},
            {"user":{"pk":"2","username":"newer"},"latest_reel_media":30},
            {"id":"ad","latest_reel_media":40},
            {"user":{"pk":"3","username":"empty"},"latest_reel_media":0}]}""")
        assertEquals(listOf("newer", "older"), InstagramDiscovery.tray(root).map { it.user.username })
    }
    @Test(expected = AppError.PublicAccessBlocked::class)
    fun `malformed tray is not successful empty state`() { InstagramDiscovery.tray(JSONObject("""{"status":"ok"}""")) }
    @Test fun `current web search connection preserves source paths for profile metadata and avatar`() {
        val root = JSONObject("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"nasa","full_name":"NASA","profile_pic_url_hd":"https://cdn.example.test/nasa.jpg","edge_followed_by":{"count":42}}}]}}}""")
        val user = InstagramDiscovery.search(root).single()
        assertEquals("nasa", user.username)
        assertEquals("instagram.search.user.pk", user.metadataSources["id"])
        assertEquals("instagram.search.user.username", user.metadataSources["username"])
        assertEquals("instagram.search.user.full_name", user.metadataSources["name"])
        assertEquals("instagram.search.user.profile_pic_url_hd", user.metadataSources["avatar"])
        assertEquals("instagram.search.user.edge_followed_by.count", user.metadataSources["followers"])
        assertFalse(user.metadataSources.values.any { it.contains("cdn.example") })
    }

}
