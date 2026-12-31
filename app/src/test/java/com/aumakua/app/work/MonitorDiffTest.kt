package com.aumakua.app.work

import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.PostType
import org.junit.Assert.*
import org.junit.Test

class MonitorDiffTest {
    private fun post(id: String, time: Long?) = PostInfo(
        mediaId = id, shortcode = "code-$id", permalink = "https://www.instagram.com/p/code-$id/",
        type = PostType.POST, caption = null, takenAt = time, receivedAt = 0, ownerUsername = "fixture",
        ownerUrl = "https://www.instagram.com/fixture/", likeCount = null, commentCount = null,
        viewCount = null, location = null, taggedUsers = emptyList(), hashtags = emptyList(), items = emptyList(),
        thumbUrl = null,
    )

    @Test fun `new profile establishes post baseline without notifications`() {
        assertTrue(MonitorDiff.postsSinceBaseline(listOf(post("new", 300)), null, true, null, 0).isEmpty())
        assertNull(MonitorDiff.newestMediaId(emptyList()))
        assertEquals("new", MonitorDiff.newestMediaId(listOf(post("new", 300), post("old", 200))))
    }

    @Test fun `known post baseline selects only newer prefix and accepts shortcode aliases`() {
        val newestFirst = listOf(post("newest", 300), post("baseline", 200), post("older", 100))
        assertEquals(listOf("newest"), MonitorDiff.postsSinceBaseline(newestFirst, "baseline", false, 0, 0).map { it.mediaId })
        assertEquals(listOf("newest"), MonitorDiff.postsSinceBaseline(newestFirst, "code-baseline", false, 0, 0).map { it.mediaId })
        assertTrue(MonitorDiff.postsSinceBaseline(newestFirst, "absent", true, 0, 0).isEmpty())
    }

    @Test fun `missing post baseline falls back to strict timestamp and excludes unknown dates`() {
        val posts = listOf(post("new", 101), post("at-boundary", 100), post("unknown", null), post("old", 99))
        assertEquals(listOf("new"), MonitorDiff.postsSinceBaseline(posts, "expired", false,
            lastCheckedAtMillis = 100_000, addedAtMillis = 0).map { it.mediaId })
        assertEquals(listOf("new", "at-boundary"), MonitorDiff.postsSinceBaseline(posts, "expired", false,
            lastCheckedAtMillis = null, addedAtMillis = 99_000).map { it.mediaId })
        val noIdentity = post("unused", 101).copy(mediaId = null, shortcode = null)
        assertEquals(listOf("new", null), MonitorDiff.postsSinceBaseline(listOf(posts.first(), noIdentity),
            baselineMediaId = null, firstCheck = false, lastCheckedAtMillis = 100_000, addedAtMillis = 0).map { it.mediaId })
    }

    @Test fun `story deltas do not notify on baseline and deduplicate later additions`() {
        val current = listOf("old", "new", "new", "newer")
        assertTrue(MonitorDiff.newStories(current, setOf("old"), firstCheck = true).isEmpty())
        assertEquals(listOf("new", "newer"), MonitorDiff.newStories(current, setOf("old"), firstCheck = false))
    }

    @Test fun `highlight changes include new edits and removals without treating first snapshot as changes`() {
        val old = mapOf("same" to "one", "edited" to "old", "removed" to "gone")
        val current = mapOf("same" to "one", "edited" to "new", "added" to "fresh")
        val first = MonitorDiff.highlights(current, emptySet(), previousSnapshot = null, firstCheck = true)
        assertEquals(emptySet<String>(), first.changedIds)
        assertEquals(0, first.removedCount)

        val changed = MonitorDiff.highlights(current, old.keys, old, firstCheck = false)
        assertEquals(setOf("edited", "added"), changed.changedIds)
        assertEquals(1, changed.removedCount)

        val withoutSnapshot = MonitorDiff.highlights(current, old.keys, previousSnapshot = null, firstCheck = false)
        assertEquals(setOf("added"), withoutSnapshot.changedIds)
        assertEquals(0, withoutSnapshot.removedCount)
    }

    @Test fun `story retention caps oldest IDs but leaves newest IDs in the rolling baseline`() {
        val previous = (0..199).map { it.toString() }.toSet()
        val kept = MonitorDiff.rememberIds(previous, listOf("200", "201"), limit = 200)
        assertEquals(200, kept.size)
        assertFalse("0" in kept)
        assertEquals(listOf("200", "201"), kept.takeLast(2))
    }
}
