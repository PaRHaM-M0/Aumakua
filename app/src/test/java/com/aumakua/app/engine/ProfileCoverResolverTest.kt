package com.aumakua.app.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProfileCoverResolverTest {
    private val post = PostInfo("123", "ABC123", "https://www.instagram.com/p/ABC123/", PostType.POST,
        null, null, 100L, "owner", "https://www.instagram.com/owner/", null, null, null, null,
        emptyList(), emptyList(), emptyList(), null)

    @Test fun `reuse validated public resolution until TTL then refresh`() = runBlocking {
        var calls = 0
        var now = 1L
        val resolver = ProfileCoverResolver({ _, _ -> calls++; post.copy(thumbUrl = "https://cdn.example/cover.jpg") }, { now })
        assertNotNull(resolver.resolve(post)?.thumbUrl)
        assertNotNull(resolver.resolve(post)?.thumbUrl)
        assertEquals(1, calls)
        now += 120_000
        resolver.resolve(post)
        assertEquals(2, calls)
    }
    @Test fun `wrong post or owner cannot replace the tile`() = runBlocking {
        assertNull(ProfileCoverResolver(load = { _, _ -> post.copy(ownerUsername = "other", thumbUrl = "https://cdn.example/x") }).resolve(post))
        assertNull(ProfileCoverResolver(load = { _, _ -> post.copy(shortcode = "OTHER", thumbUrl = "https://cdn.example/x") }).resolve(post))
    }
    @Test fun `missing identifiers never cause lookup`() = runBlocking {
        val resolver = ProfileCoverResolver(load = { _, _ -> error("must not request") })
        assertNull(resolver.resolve(post.copy(shortcode = null)))
        assertNull(resolver.resolve(post.copy(permalink = "https://www.instagram.com/p/OTHER/")))
    }
    @Test fun `empty results are not cached as successful covers`() = runBlocking {
        var calls = 0
        val resolver = ProfileCoverResolver(load = { _, _ -> calls++; post })
        assertNull(resolver.resolve(post))
        assertNull(resolver.resolve(post))
        assertEquals(2, calls)
    }
}
