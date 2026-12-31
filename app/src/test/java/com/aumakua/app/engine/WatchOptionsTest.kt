package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class WatchOptionsTest {
    private val profile = SessionApi.Profile("123", "before", "Name", "https://cdn.example/avatar.jpg?token=one", false, 20, "bio", "https://example.com")
    @Test fun `first baseline never reports a change`() {
        assertTrue(WatchOptions.changes(null, WatchOptions.snapshot(profile), WatchOptions.keys.joinToString(",")).isEmpty())
    }
    @Test fun `only selected fields cause events`() {
        val next = profile.copy(username = "after", biography = "new", isPrivate = true)
        assertEquals(setOf("username", "privacy"), WatchOptions.changes(WatchOptions.snapshot(profile),
            WatchOptions.snapshot(next), "username,privacy,posts").toSet())
    }
    @Test fun `rotating avatar query token is not an avatar change`() {
        assertTrue(WatchOptions.changes(WatchOptions.snapshot(profile), WatchOptions.snapshot(
            profile.copy(avatarUrl = "https://cdn.example/avatar.jpg?token=two")), "avatar").isEmpty())
    }
    @Test fun `unknown flags cannot accidentally enable a watcher`() {
        assertEquals(setOf("posts", "notes"), WatchOptions.selected("posts,notes,unknown"))
    }
}
