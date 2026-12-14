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
    @Test fun `current web search connection is parsed without treating a valid response as unexpected`() {
        val root = JSONObject("""{"data":{"xdt_api__v1__fbsearch__topsearch_connection":{"users":[{"user":{"pk":"123","username":"nasa"}}]}}}""")
        assertEquals("nasa", InstagramDiscovery.search(root).single().username)
    }

}
