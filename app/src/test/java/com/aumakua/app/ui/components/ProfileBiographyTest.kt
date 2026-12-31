package com.aumakua.app.ui.components

import org.junit.Assert.*
import org.junit.Test

class ProfileBiographyTest {
    @Test fun `mentions preserve names dots and underscores but exclude email and overlong usernames`() {
        val text = "Art @maneli.aygani.artclass, سلام (@other_page). mail@example.com @" + "a".repeat(31)
        val mentions = biographyMentions(text)
        assertEquals(listOf("maneli.aygani.artclass", "other_page"), mentions.map { it.second })
        mentions.forEach { (range, username) -> assertEquals("@$username", text.substring(range)) }
    }
}
