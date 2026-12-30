package com.aumakua.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesRepositoryTest {
    private fun snapshot() = FavoritesRepository.Snapshot(
        profiles = listOf(
            FavoritesRepository.Profile("alpha", "Alpha", null, 1, setOf("source", "keep"),
                mapOf("source" to 10, "keep" to 7)),
            FavoritesRepository.Profile("beta", "Beta", null, 2, setOf("source"), mapOf("source" to 20)),
            FavoritesRepository.Profile("gamma", "Gamma", null, 3, setOf("keep"), mapOf("keep" to 30)),
        ),
        categories = listOf(
            FavoritesRepository.Category("source", "From"),
            FavoritesRepository.Category("keep", "Keep"),
            FavoritesRepository.Category("target", "Target"),
        ),
    )

    @Test fun `renaming keeps category identity and all memberships`() {
        val old = snapshot()
        val renamed = FavoritesRepository.rename(old, "source", "  Archive  ")
        assertEquals(FavoritesRepository.Category("source", "Archive"), renamed.categories.first())
        assertEquals(old.profiles, renamed.profiles)
        assertThrows(IllegalArgumentException::class.java) { FavoritesRepository.rename(old, "source", "Keep") }
        assertThrows(IllegalArgumentException::class.java) { FavoritesRepository.rename(old, "missing", "New") }
    }

    @Test fun `multi-profile move is one snapshot and preserves other memberships and dates`() {
        val old = snapshot()
        val moved = FavoritesRepository.move(old, setOf("ALPHA", "beta"), "target", "source", movedAt = 100)
        assertEquals(setOf("keep", "target"), moved.profiles[0].categories)
        assertEquals(mapOf("keep" to 7L, "target" to 100L), moved.profiles[0].categoryAddedAt)
        assertEquals(setOf("target"), moved.profiles[1].categories)
        assertEquals(mapOf("target" to 100L), moved.profiles[1].categoryAddedAt)
        assertEquals(old.profiles[2], moved.profiles[2])
        assertEquals(old.categories, moved.categories)
        assertNotEquals(old, moved)
    }

    @Test fun `move to uncategorized removes only the source membership`() {
        val moved = FavoritesRepository.move(snapshot(), setOf("alpha"), null, "source", movedAt = 100)
        assertEquals(setOf("keep"), moved.profiles.first().categories)
        assertEquals(mapOf("keep" to 7L), moved.profiles.first().categoryAddedAt)
    }

    @Test fun `bulk removal and category deletion clean stale memberships atomically`() {
        val old = snapshot()
        val withoutPeople = FavoritesRepository.withoutProfiles(old, setOf("ALPHA", "gamma"))
        assertEquals(listOf("beta"), withoutPeople.profiles.map { it.username })
        val withoutCategory = FavoritesRepository.withoutCategory(old, "source")
        assertEquals(listOf("keep", "target"), withoutCategory.categories.map { it.id })
        assertTrue(withoutCategory.profiles.all { "source" !in it.categories && "source" !in it.categoryAddedAt })
        assertEquals(old, FavoritesRepository.withoutCategory(old, "absent"))
    }
}
