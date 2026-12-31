package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class ArchiveDetailsTest {
    private val stored = PostInfo("PINTEREST:123", null, "https://www.pinterest.com/pin/123/", PostType.POST,
        "Saved caption", null, 100L, "saved_owner", "https://www.pinterest.com/pin/123/", 12, 3, null, null,
        listOf(TaggedUser("tagged")), listOf("#saved"), emptyList(), "https://i.pinimg.com/saved.jpg")
    @Test fun `missing optional fields cannot erase archived caption or details`() {
        val refreshed = stored.copy(caption = "", likeCount = null, commentCount = null, thumbUrl = null,
            hashtags = emptyList(), taggedUsers = emptyList(), receivedAt = 200)
        val merged = ArchiveDetails.merge(stored, refreshed)
        assertEquals("Saved caption", merged.caption)
        assertEquals(12L, merged.likeCount)
        assertEquals(100L, merged.receivedAt)
        assertEquals(stored.hashtags, merged.hashtags)
        assertEquals(stored.taggedUsers, merged.taggedUsers)
        assertEquals(stored.thumbUrl, merged.thumbUrl)
    }
    @Test fun `external archive resolves matching media without needing Instagram shortcode`() {
        val item = ExternalMedia("123", "Title", "owner", "https://i.pinimg.com/live.jpg", emptyList(), false,
            isVideo = false, caption = "Live caption")
        val post = ArchiveDetails.external(stored, listOf(item))
        assertEquals("Live caption", post.caption)
        assertEquals("owner", post.ownerUsername)
        assertEquals("https://i.pinimg.com/live.jpg", post.items.single().imageUrl)
        assertEquals(stored.mediaId, post.mediaId)
    }
    @Test fun `another media item cannot replace the archived post`() {
        try {
            ArchiveDetails.external(stored, listOf(ExternalMedia("999", "wrong", "other", null, emptyList(), false)))
            fail("Must reject identity change")
        } catch (error: AppError.ExternalAccessBlocked) { assertEquals("archive-media-identity-changed", error.stage) }
    }
}
