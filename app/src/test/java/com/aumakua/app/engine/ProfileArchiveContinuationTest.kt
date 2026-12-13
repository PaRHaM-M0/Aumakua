package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import org.junit.Assert.*
import org.junit.Test

class ProfileArchiveContinuationTest {
    @Test fun `overlapping pages may advance but cycles cannot`() {
        val seen = mutableSetOf<String>()
        var empty = ProfileArchiveParts.advance("a", 12, seen, 0)
        empty = ProfileArchiveParts.advance("b", 0, seen, empty)
        assertEquals(1, empty)
        assertEquals(0, ProfileArchiveParts.advance("c", 8, seen, empty))
        try { ProfileArchiveParts.advance("b", 5, seen, 0); fail() }
        catch (_: AppError.PublicAccessBlocked) { }
    }
    @Test fun `bounded empty continuations and genuine terminal count validation`() {
        val seen = mutableSetOf<String>()
        var empty = ProfileArchiveParts.advance("a", 0, seen, 0)
        empty = ProfileArchiveParts.advance("b", 0, seen, empty)
        try { ProfileArchiveParts.advance("c", 0, seen, empty); fail() }
        catch (_: AppError.PublicAccessBlocked) { }
        ProfileArchiveParts.advance(null, 0, mutableSetOf(), 2)
        try { ProfileArchiveParts.validateCount(7, 6); fail() }
        catch (_: AppError.PublicAccessBlocked) { }
        ProfileArchiveParts.validateCount(7, 7)
        assertEquals(listOf(500, 500, 1), ProfileArchiveParts.split((1..1001).toList()).map { it.size })
    }
}
