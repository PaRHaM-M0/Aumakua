package com.aumakua.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkParserTest {
    @Test fun `maneli shared story strips hvrq without changing target`() {
        val url = "https://www.instagram.com/stories/maneliaygani/4051570549670178876?utm_source=ig_story_item_share&hvrq=NWF3Z2FqNTdndzhv"
        assertEquals(LinkParser.Parsed.Story("maneliaygani", "4051570549670178876"), LinkParser.parse(url))
        assertEquals("https://www.instagram.com/stories/maneliaygani/4051570549670178876", LinkParser.extractUrl(url))
        assertEquals(LinkParser.parse(url), LinkParser.parse(LinkParser.extractUrl(url)!!))
    }

    @Test fun `nazanin shared links strip trackers but retain exact identities`() {
        val story = "https://www.instagram.com/stories/nazanin.aygani/4052080003335373681?utm_source=ig_story_item_share&lqvp=MXZkZ3A4Z3BtOWYwYw=="
        assertEquals("https://www.instagram.com/stories/nazanin.aygani/4052080003335373681", LinkParser.extractUrl(story))
        assertEquals(LinkParser.Parsed.Story("nazanin.aygani", "4052080003335373681"), LinkParser.parse(story))
        val highlight = "https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDQ1MzU0OTIzMjUwNTU4?story_media_id=3570833841587609056_1136775254&bqrl=NzA0dTI3dGhqdGgx"
        assertEquals(LinkParser.Parsed.Highlight("18045354923250558", null, "3570833841587609056", "1136775254"), LinkParser.parse(highlight))
        assertFalse(LinkParser.extractUrl(highlight)!!.contains("bqrl"))
        assertEquals(LinkParser.parse(highlight), LinkParser.parse(LinkParser.extractUrl(highlight)!!))
    }

    @Test fun `beta21 phone failure links retain exact targets`() {
        assertEquals(LinkParser.Parsed.Story("nealsoltani", "4051165640632907614"), LinkParser.parse("https://www.instagram.com/stories/nealsoltani/4051165640632907614?utm_source=ig_story_item_share&fqnt=czNiZXdqbHMyN3Y1"))
        val url = "https://www.instagram.com/s/aGlnaGxpZ2h0OjE3OTI0MDMzMTAwMTgyOTQ4?story_media_id=3970819258341071671_1428711664&gwpx=MThidXAybTlmZ2xmNw=="
        assertEquals(LinkParser.Parsed.Highlight("17924033100182948", null, "3970819258341071671", "1428711664"), LinkParser.parse(url))
        assertEquals(LinkParser.parse(url), LinkParser.parse(LinkParser.extractUrl(url)!!))
    }


    @Test fun `phone story keeps full identity after tracking removal`() {
        val original = "https://www.instagram.com/stories/realrudyreyes/4051383904723512573?utm_source=ig_story_item_share&gwpx=MXhoZDdrZzI4dnIxcA=="
        val clean = "https://www.instagram.com/stories/realrudyreyes/4051383904723512573"
        assertEquals(clean, LinkParser.extractUrl(original))
        assertEquals(LinkParser.parse(original), LinkParser.parse(clean))
        assertEquals(LinkParser.Parsed.Story("realrudyreyes", "4051383904723512573"), LinkParser.parse(original))
    }
    @Test fun `new phone highlight retains collection media and owner`() {
        val original = "https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MTQ5NjI5MTYyNTk0NzAz?story_media_id=3990429674982398820_1428711664&bqrl=dW1rMjQzMWp0YTkz"
        assertEquals(LinkParser.Parsed.Highlight("18149629162594703", null, "3990429674982398820", "1428711664"), LinkParser.parse(original))
        assertEquals(LinkParser.parse(original), LinkParser.parse(LinkParser.extractUrl(original)!!))
    }

    @Test fun `shared highlight targets media without filtering other items`() {
        val url = "https://www.instagram.com/s/aGlnaGxpZ2h0OjQy?story_media_id=55_123"
        val items = listOf(MediaItem(1, false, "https://cdn.invalid/1", emptyList(), "44"),
            MediaItem(2, false, "https://cdn.invalid/2", emptyList(), "55_123"))
        assertEquals(2, LinkParser.initialItem(url, items))
        assertEquals(2, items.size)
    }
    @Test fun `invalid selection parameters are ignored without damaging link`() {
        for (value in listOf("0", "-1", "NaN", "999999999999999999999"))
            assertNull((LinkParser.parse("https://www.instagram.com/p/code/?img_index=$value") as LinkParser.Parsed.Post).initialItem)
        for (url in listOf("https://user@instagram.com/p/code/", "https://instagram.com:8443/p/code/",
            "https://instagram.com/s/%%%%", "https://instagram.com/s/aGlnaGxpZ2h0Om5vcGU"))
            assertTrue(url, LinkParser.parse(url) is LinkParser.Parsed.Invalid)
    }

    @Test fun `encoded highlight share preserves target item and owner hint`() {
        val input = "https://www.instagram.com/s/aGlnaGxpZ2h0OjE4MDQ1NzExNzEzNjY2NTQy?story_media_id=3740382616776383598_234496522&cnvx=MWxucGp4eThjazRoNQ=="
        val parsed = LinkParser.parse(input) as LinkParser.Parsed.Highlight
        assertEquals("18045711713666542", parsed.highlightId)
        assertEquals("3740382616776383598", parsed.mediaId)
        assertEquals("234496522", parsed.ownerId)
        assertFalse(LinkParser.extractUrl(input)!!.contains("cnvx"))
    }
    @Test fun `carousel keeps fifth item but drops tracking`() {
        val input = "https://www.instagram.com/p/DY13c0zgAM2/?img_index=5&fqnt=aWdidjFrem94N3N1"
        val parsed = LinkParser.parse(input) as LinkParser.Parsed.Post
        assertEquals("DY13c0zgAM2", parsed.code)
        assertEquals(5, parsed.initialItem)
        assertEquals("https://www.instagram.com/p/DY13c0zgAM2?img_index=5", LinkParser.extractUrl(input))
        val items = (1..6).map { MediaItem(it, false, "https://example.invalid/$it.jpg", emptyList(), null) }
        assertEquals(5, LinkParser.initialItem(input, items))
        assertNull(LinkParser.initialItem(input, items.take(3)))
        assertEquals(6, items.size)
    }
    @Test fun `reserved incomplete and malformed links are never profiles`() {
        for (url in listOf("https://www.instagram.com/s/", "https://www.instagram.com/p/",
            "https://www.instagram.com/s/bm90LWhpZ2hsaWdodA", "https://www.instagram.com/p/code/extra/",
            "https://instagram.com.evil.example/p/code/", "https://evil.example/?next=https://www.instagram.com/p/code/"))
            assertTrue(url, LinkParser.parse(url) is LinkParser.Parsed.Invalid)
    }

    @Test
    fun `parses single photo post`() {
        val p = LinkParser.parse("https://www.instagram.com/p/Cxample123/")
        assertTrue(p is LinkParser.Parsed.Post)
        p as LinkParser.Parsed.Post
        assertEquals("Cxample123", p.code)
        assertEquals(LinkParser.Parsed.Post.Kind.P, p.kind)
    }

    @Test
    fun `parses reel link`() {
        val p = LinkParser.parse("https://www.instagram.com/reel/DEF456ghi/")
        assertTrue(p is LinkParser.Parsed.Post)
        assertEquals(LinkParser.Parsed.Post.Kind.REEL, (p as LinkParser.Parsed.Post).kind)
    }

    @Test
    fun `parses reels plural path`() {
        val p = LinkParser.parse("https://instagram.com/reels/XYZ789abc/")
        assertTrue(p is LinkParser.Parsed.Post)
        assertEquals(LinkParser.Parsed.Post.Kind.REEL, (p as LinkParser.Parsed.Post).kind)
    }

    @Test
    fun `extracts url from messy text`() {
        val text = "Check this https://www.instagram.com/p/AbCdEf123/?igsh=xyz out!"
        val url = LinkParser.extractUrl(text)
        assertEquals("https://www.instagram.com/p/AbCdEf123", url)
        val parsed = LinkParser.parse(text)
        assertTrue(parsed is LinkParser.Parsed.Post)
    }

    @Test
    fun `parses story link`() {
        val p = LinkParser.parse("https://www.instagram.com/stories/user.name/1234567890/")
        assertTrue(p is LinkParser.Parsed.Story)
        p as LinkParser.Parsed.Story
        assertEquals("user.name", p.username)
        assertEquals("1234567890", p.mediaId)
    }

    @Test
    fun `parses highlight link before story regex`() {
        val p = LinkParser.parse("https://www.instagram.com/stories/highlights/9876543210/")
        assertTrue(p is LinkParser.Parsed.Highlight)
        assertEquals("9876543210", (p as LinkParser.Parsed.Highlight).highlightId)
    }

    @Test
    fun `parses profile link`() {
        val p = LinkParser.parse("https://www.instagram.com/some.user_name/")
        assertTrue(p is LinkParser.Parsed.Profile)
        assertEquals("some.user_name", (p as LinkParser.Parsed.Profile).username)
    }

    @Test
    fun `rejects explore and non instagram`() {
        assertTrue(LinkParser.parse("https://www.instagram.com/explore/tags/cats/") is LinkParser.Parsed.Invalid)
        assertTrue(LinkParser.parse("https://example.com/p/abc/") is LinkParser.Parsed.Invalid)
        assertTrue(LinkParser.parse("hello world") is LinkParser.Parsed.Invalid)
    }

    @Test
    fun `bare username detection`() {
        assertEquals("alice_2024", LinkParser.looksLikeUsername("@alice_2024"))
        assertEquals("bob", LinkParser.looksLikeUsername("bob"))
        assertNull(LinkParser.looksLikeUsername("not a name!"))
    }

    @Test
    fun `shortcode media id conversions roundtrip`() {
        val code = "CxKJ9nAbCd"
        val id = LinkParser.mediaIdFromShortcode(code)
        assertTrue(id.all { it.isDigit() })
        assertEquals(code, LinkParser.shortcodeFromMediaId(id))
        // Known conversion: shortcode "2" ↔ id 1? No: '2' index 54 → 54.
        assertEquals("54", LinkParser.mediaIdFromShortcode("2"))
    }

    @Test
    fun `permalink and embed path builders`() {
        assertEquals(
            "https://www.instagram.com/p/abc/",
            LinkParser.permalink("abc", LinkParser.Parsed.Post.Kind.P),
        )
        assertEquals(
            "https://www.instagram.com/reel/abc/",
            LinkParser.permalink("abc", LinkParser.Parsed.Post.Kind.REEL),
        )
        assertEquals(
            "/p/abc/embed/captioned/",
            LinkParser.embedPath("abc", LinkParser.Parsed.Post.Kind.P),
        )
        assertEquals(
            "/reel/abc/embed/captioned/",
            LinkParser.embedPath("abc", LinkParser.Parsed.Post.Kind.REEL),
        )
    }

    @Test
    fun `share link parses`() {
        val p = LinkParser.parse("https://www.instagram.com/share/AbC123/")
        assertTrue(p is LinkParser.Parsed.Share)
        assertEquals("AbC123", (p as LinkParser.Parsed.Share).token)
    }
    @Test
    fun `tracking and fragment are removed from shared reel`() {
        assertEquals("https://www.instagram.com/reel/DgmmNG4K3iZ",
            LinkParser.extractUrl("https://www.instagram.com/reel/DgmmNG4K3iZ/?knvt=N3J3cnNhdXNnejZu#extra"))
    }
    @Test fun `profile inputs accept username and cleaned link`() {
        assertEquals("alice", LinkParser.profileUsername("@alice"))
        assertEquals("alice", LinkParser.profileUsername("https://www.instagram.com/alice/?igsh=tracking"))
        assertNull(LinkParser.profileUsername("https://www.instagram.com/reel/Code/"))
        assertEquals("https://www.instagram.com/alice/", LinkParser.inputUrl("alice"))
    }
}
