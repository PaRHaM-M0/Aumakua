package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class BatchLinksTest {
    @Test fun `Persian Pinterest board redirect is supported and share trackers removed`() {
        val board = ServiceLinks.parse("https://www.pinterest.com/estabadesu/%D9%85%D9%86-%D9%86%D9%85%D8%AF/?invite_code=tracking&sender=tracking")!!
        assertTrue(ServiceLinks.isPinterestBoard(board))
        assertFalse(board.url.contains("sender"))
        assertNotNull(ServiceLinks.redirectUrl(ServiceLinks.Service.PINTEREST, board.url))
    }

    @Test fun `extract three reels from named multiline share text`() {
        val parsed = BatchLinks.parse("""Steve 🫧
https://www.instagram.com/reel/Dfz1UrMCwbd/?utm_source=ig_web_copy_link&avpt=NTc4MTIwNjQ2YQ==
https://www.instagram.com/reel/DghqQFxNE7q/?utm_source=ig_web_copy_link&cnvx=NTc4MTIwNjQ2YQ==
https://www.instagram.com/reel/Dd9gW5EwSN0/?jplx=MWRtaXFicGlxZmJxMQ==""")
        assertEquals(3, parsed.urls.size)
        assertTrue(parsed.invalid.isEmpty())
        assertTrue(parsed.urls.all { '?' !in it })
    }
    @Test fun `provider URL aliases deduplicate by canonical media IDs`() {
        val input = BatchLinks.parse("""https://www.youtube.com/shorts/8vpN5ILAK0Q?si=share
            https://youtu.be/8vpN5ILAK0Q?t=22
            https://twitter.com/creator/status/1234567890123456789/photo/1
            https://x.com/i/web/status/1234567890123456789
            https://www.pinterest.com/pin/123456789/
            https://pinterest.com/pin/board-name--123456789/""".trimIndent())
        assertEquals(3, input.urls.size)
        assertEquals(3, input.duplicates)
        assertTrue(input.invalid.isEmpty())
    }

    @Test fun `external share tracking is not part of media identity`() {
        assertEquals(ServiceLinks.parse("https://pin.it/66SqBdVxY"), ServiceLinks.parse("https://pin.it/66SqBdVxY?utm_source=share"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", ServiceLinks.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=tracker&utm_source=share")!!.url)
    }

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
    @Test fun `owner and page paths cannot escape their folders and page identity is stable`() {
        assertEquals("Download/Aumakua/sample.name/", StoragePaths.relative("@Sample.Name"))
        assertEquals("Download/Aumakua/sample.name/ABC123/", StoragePaths.relative("@Sample.Name", "ABC123"))
        assertEquals("id_8f8615428780", StoragePaths.pageId("unsafe/page"))
        assertEquals("id_ca7f26a14eab", StoragePaths.pageId("../private"))
        for (value in listOf("..", "../private", "a/b", "", "https://example.com"))
            assertEquals("Download/Aumakua/_unknown_owner/", StoragePaths.relative(value))
    }
    @Test fun `adjacent links mixed case schemes and CRLF never merge posts`() {
        val text = "https://www.instagram.com/p/ONE/Http://www.instagram.com/p/TWO/\r\nhttps://www.instagram.com/p/THREE/"
        val parsed = BatchLinks.parse(text)
        assertEquals(3, parsed.urls.size)
        assertTrue(parsed.invalid.isEmpty())
        val normalized = BatchLinks.separateLinks(text)
        assertEquals(normalized, BatchLinks.separateLinks(normalized))
        assertTrue(normalized.contains("\nHttp://"))
    }
    @Test fun `foreign authority credentials malformed prefixes and incomplete schemes remain errors`() {
        for (text in listOf("https://evil.example/instagram.com/p/ABC/", "https://user@instagram.com/p/ABC/", "https://")) {
            assertEquals(listOf(text), BatchLinks.parse(text).invalid)
        }
    }

    @Test fun `clean numbered editor output contains only unique processable links and reparses identically`() {
        val parsed = BatchLinks.parse("""notes
https://www.instagram.com/p/ONE/?utm_source=share
https://unsupported.example/item
https://www.instagram.com/p/ONE/
https://www.instagram.com/reel/TWO/""")
        val cleaned = BatchLinks.numbered(parsed.urls)
        assertEquals("1. https://www.instagram.com/p/ONE\n2. https://www.instagram.com/reel/TWO", cleaned)
        assertEquals(parsed.urls, BatchLinks.parse(cleaned).urls)
        assertEquals("", BatchLinks.numbered(emptyList()))
    }

    @Test fun `Persian and English text is discarded and alternate routes deduplicate by post ID`() {
        val input = BatchLinks.parse("""چند لینک از دوستانم:
https://www.instagram.com/reel/SharedCode/?utm_source=share
duplicate in another format https://instagram.com/p/SharedCode/?img_index=2
unsupported https://unknown.example/SharedCode
فقط متن، بدون لینک قابل پردازش""")
        assertEquals(listOf("https://www.instagram.com/reel/SharedCode"), input.urls)
        assertEquals(1, input.duplicates)
        assertEquals(listOf("https://unknown.example/SharedCode"), input.invalid)
        assertEquals(input.urls, BatchLinks.parse(BatchLinks.numbered(input.urls)).urls)
    }

    @Test fun `plain prose is ignored and unsupported links do not discard valid links`() {
        val proseOnly = BatchLinks.parse("random words, titles, and notes")
        assertTrue(proseOnly.urls.isEmpty())
        assertTrue(proseOnly.invalid.isEmpty())

        val mixed = BatchLinks.parse("""Some notes before the links
            https://www.instagram.com/p/ABC/?igsh=share
            unsupported: https://unsupported.example/post/42
            another random line
            https://www.instagram.com/p/ABC/
        """.trimIndent())
        assertEquals(listOf("https://www.instagram.com/p/ABC"), mixed.urls)
        assertEquals(1, mixed.duplicates)
        assertEquals(listOf("https://unsupported.example/post/42"), mixed.invalid)
    }

    @Test fun `SoundCloud secret token is retained while unrelated tracking is removed`() {
        val parsed = BatchLinks.parse("""note https://soundcloud.com/artist/track?secret_token=private-access&utm_source=share""")
        assertEquals(listOf("https://soundcloud.com/artist/track?secret_token=private-access"), parsed.urls)
        assertTrue(parsed.invalid.isEmpty())
    }

    @Test fun `different SoundCloud access tokens remain distinct while repeated links deduplicate`() {
        val parsed = BatchLinks.parse("""https://m.soundcloud.com/artist/track?secret_token=one
            https://m.soundcloud.com/artist/track?secret_token=one&si=share
            https://m.soundcloud.com/artist/track?secret_token=two""".trimIndent())
        assertEquals(listOf(
            "https://m.soundcloud.com/artist/track?secret_token=one",
            "https://m.soundcloud.com/artist/track?secret_token=two",
        ), parsed.urls)
        assertEquals(1, parsed.duplicates)
    }
}
