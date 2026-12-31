package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class AccountSearchTest {
    @Test fun phraseNormalizationPreservesNamesNotOnlyExactHandles() {
        assertEquals("vin diesel", AccountSearch.normalize("  @Ｖｉｎ._-  Diesel  "))
        assertEquals("علی", AccountSearch.normalize("علي\u200f"))
        assertEquals("real.vin_diesel", LinkParser.profileUsername("@real.vin_diesel"))
    }
    @Test fun rankLimitsToFifteenAndUsesActualFollowerCountsWithUnknownLast() {
        val users = (1..20).map { InstagramDiscovery.User("$it", "user$it", "Name $it", null, it.toLong()) }
        val ranked = AccountSearch.rank(users + users.first() + InstagramDiscovery.User("21", "unknown", "", null))
        assertEquals(15, ranked.size)
        assertEquals(20L, ranked.first().followers)
        assertEquals(6L, ranked.last().followers)
    }
    @Test fun identityResolutionIsNotTruncatedByDiscoveryRanking() {
        val root = JSONObject().put("users", org.json.JSONArray((1..20).map {
            JSONObject().put("pk", "$it").put("username", "user$it").put("follower_count", it)
        }))
        assertEquals(20, InstagramDiscovery.users(root).size)
        assertEquals("user20", InstagramDiscovery.search(root).first().username)
    }
    @Test fun missingFollowerCountIsNotInventedAsZero() {
        val result = InstagramDiscovery.search(JSONObject("""{"users":[{"pk":"1","username":"sample"}]}""")).single()
        assertNull(result.followers)
    }
}
