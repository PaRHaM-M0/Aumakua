package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class LyricsCandidateTest {
    @Test fun `behind the track prose and credits never become lyrics`() {
        assertNull(LyricsCandidate.from("Behind the track\nI recorded this song with my friends in a studio. Follow us for more music."))
        assertNull(LyricsCandidate.from("Produced by A\nMixed by B\nMastered by C\nArtwork by D\nReleased by E\nWritten by F"))
    }
    @Test fun `compact multiline verse under info can be offered for review`() {
        val verse = "We walk beneath the silver light\nWe leave our shadows in the night\nThe road is calling out your name\nAnd nothing ever stays the same\nWe walk beneath the silver light\nWe leave our shadows in the night"
        assertEquals(verse, LyricsCandidate.from("Behind the track\n$verse\nhttps://example.com"))
    }
}
