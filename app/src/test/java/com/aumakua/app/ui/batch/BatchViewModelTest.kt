package com.aumakua.app.ui.batch

import com.aumakua.app.engine.ExternalMedia
import com.aumakua.app.engine.MediaItem
import com.aumakua.app.engine.PostInfo
import com.aumakua.app.engine.PostType
import com.aumakua.app.engine.VideoVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchViewModelTest {
    private fun post(items: List<MediaItem>) = PostInfo(
        mediaId = "canonical-post-42", shortcode = "Page42", permalink = "https://www.instagram.com/p/Page42/",
        type = PostType.POST, caption = null, takenAt = null, receivedAt = 0, ownerUsername = "owner",
        ownerUrl = "https://www.instagram.com/owner/", likeCount = null, commentCount = null,
        viewCount = null, location = null, taggedUsers = emptyList(), hashtags = emptyList(),
        items = items, thumbUrl = null, sourceItemCount = items.size)

    private fun slide(index: Int) = MediaItem(index, false, "https://cdn.example/$index.jpg", emptyList(), "slide-$index")

    @Test fun `selection preserves only chosen carousel slides and updates item count`() {
        val entries = listOf(BatchViewModel.Entry("first", posts = listOf(post(listOf(slide(1), slide(2), slide(3))))))
        val selected = BatchViewModel.selectedPosts(entries, setOf(BatchViewModel.key(0, 0, 2)), emptyMap())
        assertEquals(1, selected.size)
        assertEquals(listOf("slide-2"), selected.single().items.map { it.mediaId })
        assertEquals(1, selected.single().sourceItemCount)
    }

    @Test fun `shared post aliases collapse and selected slides merge by canonical media ID`() {
        val allSlides = listOf(slide(1), slide(2))
        val entries = listOf(
            BatchViewModel.Entry("/p/Page42", posts = listOf(post(allSlides))),
            BatchViewModel.Entry("/share/token", posts = listOf(post(allSlides))),
        )
        val selected = BatchViewModel.selectedPosts(entries, setOf(
            BatchViewModel.key(0, 0, 1), BatchViewModel.key(1, 0, 2)), emptyMap())
        assertEquals(1, selected.size)
        assertEquals("canonical-post-42", selected.single().mediaId)
        assertEquals(listOf("slide-1", "slide-2"), selected.single().items.map { it.mediaId })
        assertEquals(2, selected.single().sourceItemCount)
    }

    @Test fun `selection counter matches canonical queued Instagram and external media units`() {
        val carousel = post(listOf(slide(1), slide(2)))
        val pin = ExternalMedia("pin-1", "Pin", "owner", null, emptyList(), false,
            isVideo = false, sourceUrl = "https://www.pinterest.com/pin/123/")
        val pinAlias = pin.copy(sourceUrl = "https://www.pinterest.com/pin/board-name--123/")
        val entries = listOf(
            BatchViewModel.Entry("https://www.instagram.com/p/Page42/", posts = listOf(carousel)),
            BatchViewModel.Entry("https://www.pinterest.com/pin/123/", external = listOf(pin)),
            BatchViewModel.Entry("https://www.pinterest.com/pin/board-name--123/", external = listOf(pinAlias)),
        )
        val selected = setOf(
            BatchViewModel.key(0, 0, 1), BatchViewModel.key(0, 0, 2),
            BatchViewModel.key(1, -1, 0), BatchViewModel.key(2, -1, 0),
        )
        assertEquals("two distinct carousel slides plus one canonical external pin", 3,
            BatchViewModel.selectedItemCount(entries, selected))
        assertEquals("select all must use the same canonical dedupe rules", 3,
            BatchViewModel.selectedItemCount(entries, emptySet()))
    }

    @Test fun `video quality choice applies to the selected page media only`() {
        val video = MediaItem(1, true, null, listOf(
            VideoVariant("https://cdn.example/360.mp4", 360, 640, null),
            VideoVariant("https://cdn.example/720.mp4", 720, 1280, null)), "video-42")
        val entries = listOf(BatchViewModel.Entry("video", posts = listOf(post(listOf(video)))))
        val selected = BatchViewModel.selectedPosts(entries, emptySet(), mapOf(BatchViewModel.key(0, 0, 1) to 720))
        assertEquals("video-42", selected.single().items.single().mediaId)
        assertEquals(listOf("https://cdn.example/720.mp4"), selected.single().items.single().videoVariants.map { it.url })
        assertTrue(selected.single().sourceItemCount == 1)
    }
}
