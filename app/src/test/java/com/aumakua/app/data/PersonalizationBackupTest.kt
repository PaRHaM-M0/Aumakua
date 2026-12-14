package com.aumakua.app.data

import com.aumakua.app.core.SettingsRepository
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalizationBackupTest {
    private fun settings() = JSONObject("""{"favoritesSort":"AZ","theme":"DARK","language":"FA","calendar":"JALALI","quality":"HIGHEST","showStats":true,"autoMetadata":false,"notifyPost":true,"notifyStory":false,"timezone":"UTC"}""")
    private fun document() = JSONObject().put("format", "aumakua-personalization").put("version", 1)
        .put("settings", settings()).put("favorites", FavoritesRepository.encode(FavoritesRepository.Snapshot(listOf(
            FavoritesRepository.Profile("zeta", "Z", null, 10, setOf("one"), mapOf("one" to 20)),
            FavoritesRepository.Profile("alpha", "A", "https://scontent.cdninstagram.com/a.jpg", 30)
        ), listOf(FavoritesRepository.Category("one", "Cars")))))
    @Test fun completeRoundTripPreservesCategoryMembershipDatesAndSorts() {
        val prepared = PersonalizationBackup.prepare(document().toString())
        val restored = FavoritesRepository.decode(FavoritesRepository.encode(prepared.favorites))
        assertEquals(prepared.favorites, restored)
        assertEquals(20L, restored.profiles.first().categoryAddedAt["one"])
        assertEquals(listOf("alpha", "zeta"), FavoritesRepository.sorted(restored.profiles, FavoritesRepository.Sort.AZ).map { it.username })
        assertEquals(listOf("zeta", "alpha"), FavoritesRepository.sorted(restored.profiles, FavoritesRepository.Sort.ZA).map { it.username })
        assertEquals("alpha", FavoritesRepository.sorted(restored.profiles, FavoritesRepository.Sort.NEWEST).first().username)
        assertEquals("zeta", FavoritesRepository.sorted(restored.profiles, FavoritesRepository.Sort.OLDEST).first().username)
    }
    @Test fun malformedOrSensitiveBackupIsRejectedBeforeWriting() {
        val bad = listOf(
            document().put("version", 99), document().put("cookies", "not imported"),
            document().apply { getJSONObject("settings").put("sessionid", "not imported") },
            document().apply { getJSONObject("settings").put("theme", "UNKNOWN") },
            document().apply { getJSONObject("settings").put("notifyPost", "true") },
            document().apply { getJSONObject("favorites").getJSONArray("profiles").getJSONObject(0).put("username", "../bad") },
            document().apply { getJSONObject("favorites").getJSONArray("profiles").getJSONObject(0).put("categories", org.json.JSONArray().put("missing")) }
        )
        for (root in bad) try { PersonalizationBackup.prepare(root.toString()); fail("Invalid backup accepted") } catch (_: IllegalArgumentException) { }
    }
    @Test fun categorySortUsesMembershipDateRatherThanOriginalFavoriteDate() {
        val a = FavoritesRepository.Profile("alpha", "A", null, 1, setOf("one"), mapOf("one" to 50))
        val b = FavoritesRepository.Profile("beta", "B", null, 40, setOf("one"), mapOf("one" to 45))
        assertEquals("beta", FavoritesRepository.sorted(listOf(a, b), FavoritesRepository.Sort.NEWEST).first().username)
        assertEquals("alpha", FavoritesRepository.sorted(listOf(a, b), FavoritesRepository.Sort.NEWEST, "one").first().username)
    }
    @Test fun settingsValidatorExcludesConsentAndIdentity() {
        SettingsRepository.validatePersonalization(settings())
        try { SettingsRepository.validatePersonalization(settings().put("public_account_user_id", "123")); fail() } catch (_: IllegalArgumentException) { }
    }
    @Test(expected = IllegalArgumentException::class) fun oversizedBackupIsRejected() {
        PersonalizationBackup.prepare(" ".repeat(PersonalizationBackup.MAX_BYTES + 1))
    }
}
