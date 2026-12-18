package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class ThumbnailMediaTest {
    @Test fun `external video thumbnail becomes only a photo without video variants`() {
        val media = ExternalMedia("clip", "Title", "owner", "https://i.pinimg.com/a.jpg", emptyList(), true,
            directUrl = "https://v.pinimg.com/a.mp4")
        val post = ThumbnailMedia.from(media, "https://www.pinterest.com/pin/123/")!!
        assertFalse(post.items.single().isVideo)
        assertTrue(post.items.single().videoVariants.isEmpty())
        assertEquals(media.thumbnail, post.items.single().imageUrl)
        assertNull(post.caption)
        assertNull(ThumbnailMedia.from(media.copy(thumbnail = null), post.permalink))
    }

    @Test fun `post thumbnail preserves served image not original video`() {
        val media = ExternalMedia("clip", "Title", "owner", "https://i.pinimg.com/a.jpg", emptyList(), true)
        val post = ThumbnailMedia.from(media, "https://www.pinterest.com/pin/123/")!!
        val thumbnail = ThumbnailMedia.from(post.copy(thumbUrl = null))!!
        assertEquals(media.thumbnail, thumbnail.items.single().imageUrl)
        assertFalse(thumbnail.items.single().isVideo)
    }
}
