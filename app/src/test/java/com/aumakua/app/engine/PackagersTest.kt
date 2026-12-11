package com.aumakua.app.engine

import com.aumakua.app.core.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class PackagersTest {

    private fun post(
        code: String = "Code123",
        caption: String? = "hello, world \"quoted\"",
        username: String = "user.name",
        takenAt: Long = 1700000000L,
    ) = PostInfo(
        mediaId = "12345",
        shortcode = code,
        permalink = "https://www.instagram.com/p/$code/",
        type = PostType.POST,
        caption = caption,
        takenAt = takenAt,
        receivedAt = 1700000100L,
        ownerUsername = username,
        ownerUrl = "https://www.instagram.com/$username/",
        likeCount = 10,
        commentCount = 2,
        viewCount = null,
        location = "Tehran",
        taggedUsers = listOf(TaggedUser("cat"), TaggedUser("dog")),
        hashtags = listOf("تست", "a/b"),
        items = listOf(
            MediaItem(
                index = 1,
                isVideo = false,
                imageUrl = "https://cdn.example/1.jpg",
                videoVariants = emptyList(),
                mediaId = "1",
            ),
        ),
        thumbUrl = "https://cdn.example/1.jpg",
    )

    private val files = listOf(listOf("user.name_2026-12-11_Code123_01.jpg"))

    @Test
    fun `sanitize removes unsafe characters`() {
        assertEquals("a_b_c", Packagers.sanitizeFileName("a/b:c"))
        assertEquals("file", Packagers.sanitizeFileName("   "))
        assertEquals("name.jpg", Packagers.sanitizeFileName(" name.jpg "))
    }

    @Test
    fun `media file name uses index and extension from url`() {
        val n = Packagers.mediaFileName("user.name", "Code123", 1, false, "https://cdn/x/a.jpg?x=1")
        assertEquals("user.name_Code123_01.jpg", n)
        val v = Packagers.mediaFileName("page", null, 3, true, null)
        assertEquals("page_media_03.mp4", v)
        val t = Packagers.mediaFileName("page", "c", 2, true, "https://cdn/x/v.mov")
        assertTrue(t.endsWith(".mp4"))
    }

    @Test
    fun `csv cell escapes quotes commas and newlines`() {
        assertEquals("plain", Packagers.csvEscape("plain"))
        assertEquals("\"a,b\"", Packagers.csvEscape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Packagers.csvEscape("say \"hi\""))
        assertEquals("", Packagers.csvEscape(null))
    }

    @Test
    fun `manifest json contains required fields`() {
        val json = org.json.JSONObject(Packagers.manifestJson(listOf(post()), files))
        assertEquals("Aumakua", json.getString("app"))
        assertEquals(1, json.getInt("post_count"))
        val p = json.getJSONArray("posts").getJSONObject(0)
        assertEquals("user.name", p.getString("page"))
        assertEquals("hello, world \"quoted\"", p.getString("caption"))
        assertEquals(10, p.getInt("likes"))
        assertEquals(2, p.getInt("comments"))
        assertEquals("Tehran", p.getString("location"))
        assertEquals("cat", p.getJSONArray("tagged_users").getString(0))
        assertEquals("تست", p.getJSONArray("hashtags").getString(0))
        val f = p.getJSONArray("files")
        assertEquals(1, f.length())
        assertEquals("user.name_2026-12-11_Code123_01.jpg", f.getString(0))
        assertEquals("caption.txt", p.getString("caption_file"))
        assertEquals(1, p.getInt("item_count"))
    }

    @Test
    fun `manifest csv header and row counts match`() {
        val csv = Packagers.manifestCsv(
            listOf(post(), post(code = "Other9")),
            listOf(files[0], files[0]),
        )
        val lines = csv.lines().filter { it.isNotBlank() }
        assertTrue(lines[0].startsWith("index,media_id,shortcode"))
        assertEquals(3, lines.size) // header + 2 posts
        assertTrue(lines[1].contains("Code123"))
        assertTrue(lines[2].contains("Other9"))
    }

    @Test
    fun `caption file name depends on batch size`() {
        assertEquals("caption.txt", Packagers.captionFileName(0, 1))
        assertEquals("caption_1.txt", Packagers.captionFileName(0, 3))
        assertEquals("caption_3.txt", Packagers.captionFileName(2, 3))
    }

    @Test
    fun `zip root uses gregorian date with page and id`() {
        // 2026-12-11 12:00 UTC.
        val epoch = java.time.Instant.parse("2026-12-11T12:00:00Z").toEpochMilli()
        val root = Packagers.zipRootName(
            page = "user.name",
            id = "abc",
            epochMillis = epoch,
            calendar = SettingsRepository.CalendarType.GREGORIAN,
            locale = Locale.ENGLISH,
            timeZone = TimeZone.getTimeZone("UTC"),
        )
        assertEquals("Aumakua_2026-12-11_user.name_abc", root)
    }

    @Test
    fun `zip root uses jalali date when configured`() {
        val epoch = java.time.Instant.parse("2026-12-11T12:00:00Z").toEpochMilli()
        val root = Packagers.zipRootName(
            page = "user.name",
            id = "abc",
            epochMillis = epoch,
            calendar = SettingsRepository.CalendarType.JALALI,
            locale = Locale("fa"),
            timeZone = TimeZone.getTimeZone("Asia/Tehran"),
        )
        // 2026-12-11 = 1405-09-20 Jalali.
        assertEquals("Aumakua_1405-09-20_user.name_abc", root)
        assertTrue(root.none { it in "/\\:*?\"<>|" || it.isISOControl() })
    }

    @Test
    fun `zip file name appends extension`() {
        assertEquals("Aumakua_x.zip", Packagers.zipFileName("Aumakua_x"))
    }

    @Test
    fun `batch sidecars include manifests and per-post captions`() {
        val out = Packagers.batchSidecars(
            posts = listOf(post(), post(code = "Other9")),
            fileNames = listOf("a.jpg", "b.jpg"),
            batchName = "Aumakua_batch",
        )
        val names = out.map { it.first }
        assertTrue(names.any { it.endsWith("_manifest.csv") })
        assertTrue(names.any { it.endsWith("_manifest.json") })
        assertTrue(names.contains("user.name_Code123_caption.txt"))
        assertTrue(names.contains("user.name_Other9_caption.txt"))
        // CSV content parses to 2 data rows.
        val csv = out.first { it.first.endsWith("_manifest.csv") }.second.toString(Charsets.UTF_8)
        assertEquals(3, csv.lines().filter { it.isNotBlank() }.size)
    }
}
