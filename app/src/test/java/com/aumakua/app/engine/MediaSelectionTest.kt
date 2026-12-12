package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class MediaSelectionTest {
    private val items = (1..3).map { MediaItem(it, false, "https://example.invalid/$it.jpg", emptyList(), "$it") }
    @Test fun `no selection downloads every item including single video`() {
        assertEquals(3, MediaSelection.items(items, emptySet()).size)
        assertEquals(1, MediaSelection.items(listOf(items.first().copy(isVideo = true)), emptySet()).size)
    }
    @Test fun `one selection means one not all and renumbers output`() {
        val chosen = MediaSelection.items(items, setOf(2))
        assertEquals(listOf("https://example.invalid/2.jpg"), chosen.map { it.imageUrl })
        assertEquals(1, chosen.single().index)
    }
    @Test fun `select all preserves order and stale selection never downloads everything`() {
        assertEquals(items, MediaSelection.items(items, setOf(3, 1, 2)))
        assertTrue(MediaSelection.items(items, setOf(99)).isEmpty())
        assertTrue(MediaSelection.items(emptyList(), emptySet()).isEmpty())
    }
}
