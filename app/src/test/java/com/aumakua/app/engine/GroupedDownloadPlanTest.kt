package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class GroupedDownloadPlanTest {
    private fun post(index: Int, owner: String) = PostInfo("$index", "P$index", "https://www.instagram.com/p/P$index/",
        PostType.POST, "caption", null, 1, owner, "https://www.instagram.com/$owner/", null, null, null, null,
        emptyList(), emptyList(), listOf(MediaItem(1, false, "https://cdn.invalid/$index.jpg", emptyList(), "$index")), null)
    @Test fun `zip is one group across owners and above historical 500 post limit`() {
        val posts = (1..1201).map { post(it, "owner${it % 3}") }
        val grouped = DownloadUnits.groups(posts, true)
        assertEquals(1, grouped.size)
        assertEquals(posts, grouped.single())
    }
    @Test fun `files opt out isolates every carousel item without changing original count`() {
        val base = post(1, "owner")
        val carousel = base.copy(items = (1..3).map { base.items.single().copy(index = it) })
        val groups = DownloadUnits.groups(listOf(carousel, post(2, "other")), false)
        assertEquals(4, groups.size)
        assertTrue(groups.all { it.size == 1 && it.single().items.size == 1 })
        assertTrue(groups.take(3).all { it.single().sourceItemCount == 3 })
    }
}
