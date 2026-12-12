package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class BatchLinksTest {
    @Test fun `200 and more links are preserved without truncation`() {
        val urls = (1..240).map { "https://www.instagram.com/p/Test$it/" }
        val input = BatchLinks.parse(urls.joinToString("\n"))
        assertEquals(240, input.urls.size)
        assertTrue(input.invalid.isEmpty())
    }
    @Test fun `trackers and duplicates are removed and invalid inputs stay visible`() {
        val input = BatchLinks.parse("https://www.instagram.com/p/ABC/?igsh=x\nhttps://www.instagram.com/p/ABC/ https://evil.example/a")
        assertEquals(listOf("https://www.instagram.com/p/ABC"), input.urls)
        assertEquals(1, input.duplicates)
        assertEquals(listOf("https://evil.example/a"), input.invalid)
    }
    @Test fun `profile links remain avatar download inputs not whole account downloads`() {
        assertEquals(1, BatchLinks.parse("https://www.instagram.com/sample/").urls.size)
    }
    @Test fun `owner paths cannot escape root and never merge into another users folder`() {
        assertEquals("Download/Aumakua/sample.name/", StoragePaths.relative("@Sample.Name"))
        for (value in listOf("..", "../private", "a/b", "", "https://example.com"))
            assertEquals("Download/Aumakua/_unknown_owner/", StoragePaths.relative(value))
    }
}
