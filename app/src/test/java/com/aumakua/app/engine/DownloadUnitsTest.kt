package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class DownloadUnitsTest {
    private fun fixture() = ThumbnailMedia.from(
        ExternalMedia("clip", "Title", "owner", "https://i.pinimg.com/a.jpg", emptyList(), false),
        "https://www.instagram.com/p/fixture/")!!

    @Test fun `carousel tasks retain original indices and collection count`() {
        val base = fixture()
        val post = base.copy(items = (1..3).map { base.items.single().copy(index = it, mediaId = "$it") })
        val units = DownloadUnits.posts(listOf(post))
        assertEquals(3, units.size)
        assertEquals(listOf(1, 2, 3), units.map { it.items.single().index })
        assertTrue(units.all { it.sourceItemCount == 3 && it.permalink == post.permalink })
        assertEquals(units, DownloadUnits.posts(units))
        units.forEach { assertEquals(it, PostInfo.fromJson(it.toJson())) }
        val collaboration = units.first().copy(collaborators = listOf("one", "two"))
        assertEquals(collaboration, PostInfo.fromJson(collaboration.toJson()))
    }

    @Test fun `bundle task total includes all selected providers and summary item hints`() {
        val summary = fixture().copy(items = emptyList(), sourceItemCount = 3)
        assertEquals(7, DownloadUnits.bundleItemCount(listOf(summary, fixture()), listOf(2, 1)))
        assertEquals(0, DownloadUnits.bundleItemCount(emptyList(), emptyList()))
    }

    @Test fun `unresolved summaries remain independent and selected count never reports zero`() {
        val base = fixture()
        val summary = base.copy(items = emptyList(), sourceItemCount = 3)
        val single = base.copy(items = emptyList(), sourceItemCount = 0)
        assertEquals(listOf(summary, summary), DownloadUnits.posts(listOf(summary, summary)))
        assertTrue(DownloadUnits.posts(emptyList()).isEmpty())
        assertEquals(4, DownloadUnits.selectedItemCount(listOf(summary, single), setOf(0, 1)))
        assertEquals(0, DownloadUnits.selectedItemCount(listOf(summary, single), emptySet()))
    }
}
