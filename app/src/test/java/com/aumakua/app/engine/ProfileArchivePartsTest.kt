package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class ProfileArchivePartsTest {
    @Test fun `exact boundaries and last part retain every post exactly once`() {
        for ((count, expected) in listOf(0 to emptyList(), 499 to listOf(499), 500 to listOf(500),
            501 to listOf(500, 1), 1201 to listOf(500, 500, 201))) {
            val posts = (0 until count).toList()
            val parts = ProfileArchiveParts.split(posts)
            assertEquals(expected, parts.map { it.size })
            assertEquals(posts, parts.flatten())
        }
    }
    @Test fun `terminal cursor cannot disguise known truncated profile`() {
        try { ProfileArchiveParts.validateCount(1201L, 12); fail("Known incomplete feed must not queue as complete") }
        catch (e: com.aumakua.app.core.AppError.PublicAccessBlocked) {
            assertTrue(e.stage.startsWith("profile-archive-incomplete"))
        }
        ProfileArchiveParts.validateCount(500L, 500)
        ProfileArchiveParts.validateCount(null, 12)
    }
    @Test fun `carousel stays intact at boundary`() {
        val carousel = listOf("one.jpg", "two.mp4", "three.jpg")
        val posts = List(499) { listOf("$it.jpg") } + listOf(carousel, listOf("last.jpg"))
        val parts = ProfileArchiveParts.split(posts)
        assertSame(carousel, parts[0][499])
        assertEquals(listOf("last.jpg"), parts[1].single())
    }
}
