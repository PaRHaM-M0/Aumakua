package com.aumakua.app.engine

import com.aumakua.app.core.SettingsRepository
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
        assertEquals("1.txt", p.getString("caption_file"))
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
        assertEquals("1.txt", Packagers.captionFileName(0, 1))
        assertEquals("1.txt", Packagers.captionFileName(0, 3))
        assertEquals("3.txt", Packagers.captionFileName(2, 3))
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
    @Test
    fun `zip has numbered media and caption even when empty beyond twelve posts`() {
        val directory = java.nio.file.Files.createTempDirectory("zip-numbering").toFile()
        try {
            val media = (1..25).map { number -> java.io.File(directory, "$number.jpg").apply { writeText("image $number") } }
            val posts = (1..25).map { post(code = "Code$it", caption = if (it == 25) null else "caption $it") }
            val bytes = java.io.ByteArrayOutputStream()
            Packagers.writeZip(bytes, posts, media.map { listOf(it.absolutePath) },
                posts.map { listOf("original.jpg") }, "root")
            val entries = mutableMapOf<String, String>()
            java.util.zip.ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                }
            }
            for (number in 1..25) {
                assertTrue(entries.containsKey("root/user.name/Code$number/original.jpg"))
                assertTrue(entries.containsKey("root/$number.txt"))
            }
            assertEquals("", entries["root/25.txt"])
            assertEquals("caption 13", entries["root/13.txt"])
            assertTrue(entries.getValue("root/manifest.csv").contains("25.txt"))
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun `carousel slides share post number`() {
        assertEquals("3_1.jpg", Packagers.zipMediaFileName(2, 0, 2, "old.jpg"))
        assertEquals("3_2.mp4", Packagers.zipMediaFileName(2, 1, 2, "old.mp4"))
        assertEquals("1001.jpg", Packagers.zipMediaFileName(1000, 0, 1, "old.jpg"))
    }
    @Test fun `ZIP carousel entries and manifest paths include the owner and canonical page ID`() {
        val directory = java.nio.file.Files.createTempDirectory("zip-page-id").toFile()
        try {
            val media = listOf(1, 2).map { index ->
                java.io.File(directory, "$index.jpg").apply { writeText("slide $index") }
            }
            val carousel = post(code = "Carousel42").copy(items = listOf(
                post().items.single().copy(index = 1, mediaId = "child-1"),
                post().items.single().copy(index = 2, mediaId = "child-2"),
            ))
            val bytes = java.io.ByteArrayOutputStream()
            Packagers.writeZip(bytes, listOf(carousel), listOf(media.map { it.path }),
                listOf(listOf("first.jpg", "second.jpg")), "root")
            val entries = mutableMapOf<String, ByteArray>()
            java.util.zip.ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
                while (true) { val entry = zip.nextEntry ?: break; entries[entry.name] = zip.readBytes() }
            }
            assertTrue(entries.containsKey("root/user.name/Carousel42/first.jpg"))
            assertTrue(entries.containsKey("root/user.name/Carousel42/second.jpg"))
            val files = org.json.JSONObject(entries.getValue("root/manifest.json").toString(Charsets.UTF_8))
                .getJSONArray("posts").getJSONObject(0).getJSONArray("files")
            assertEquals("user.name/Carousel42/first.jpg", files.getString(0))
            assertEquals("user.name/Carousel42/second.jpg", files.getString(1))
        } finally { directory.deleteRecursively() }
    }

    @Test fun `ZIP and separate-file export use the same owner page path and media basename`() {
        val directory = java.nio.file.Files.createTempDirectory("zip-file-parity").toFile()
        try {
            val media = java.io.File(directory, "stage.jpg").apply { writeText("same bytes") }
            val post = post(code = "Parity42", username = "User.Name")
            val downloadedAt = 1700000100L
            val name = DownloadNames.media("post", post.ownerUsername, post.shortcode, downloadedAt, 1, "jpg")
            val relative = StoragePaths.relative(post.ownerUsername, DownloadNames.pageId(post)).removePrefix("Download/Aumakua/") + name
            val bytes = java.io.ByteArrayOutputStream()
            Packagers.writeZip(bytes, listOf(post), listOf(listOf(media.path)), listOf(listOf(name)), "batch")
            val entries = mutableMapOf<String, ByteArray>()
            java.util.zip.ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
                while (true) { val entry = zip.nextEntry ?: break; entries[entry.name] = zip.readBytes() }
            }
            assertArrayEquals(media.readBytes(), entries.getValue("batch/$relative"))
            val manifest = org.json.JSONObject(entries.getValue("batch/manifest.json").toString(Charsets.UTF_8))
                .getJSONArray("posts").getJSONObject(0).getJSONArray("files").getString(0)
            assertEquals(relative, manifest)
            assertEquals("Download/Aumakua/user.name/Parity42/$name",
                StoragePaths.relative(post.ownerUsername, DownloadNames.pageId(post)) + name)
        } finally { directory.deleteRecursively() }
    }

    @Test fun `ZIP refuses traversal names and distinct bytes that collide at one canonical path`() {
        val directory = java.nio.file.Files.createTempDirectory("zip-collision").toFile()
        try {
            val first = java.io.File(directory, "first.jpg").apply { writeText("first") }
            val second = java.io.File(directory, "second.jpg").apply { writeText("second") }
            try {
                Packagers.writeZip(java.io.ByteArrayOutputStream(), listOf(post(), post()),
                    listOf(listOf(first.path), listOf(second.path)), listOf(listOf("same.jpg"), listOf("same.jpg")), "root")
                fail("Colliding canonical page path must not create duplicate ZIP entries")
            } catch (_: IllegalArgumentException) { }
            try {
                Packagers.writeZip(java.io.ByteArrayOutputStream(), listOf(post()), listOf(listOf(first.path)),
                    listOf(listOf("../escape.jpg")), "root")
                fail("ZIP media path traversal must be rejected")
            } catch (_: IllegalArgumentException) { }
        } finally { directory.deleteRecursively() }
    }

    @Test fun `zip contains one copy of equal media bytes across different posts and providers`() {
        val directory = java.nio.file.Files.createTempDirectory("zip-dedup").toFile()
        try {
            val first = java.io.File(directory, "instagram.jpg").apply { writeText("same photo bytes") }
            val duplicate = java.io.File(directory, "pinterest.jpg").apply { writeBytes(first.readBytes()) }
            val different = java.io.File(directory, "other.jpg").apply { writeText("different photo bytes") }
            val out = java.io.ByteArrayOutputStream()
            Packagers.writeZip(out, listOf(post(), post(code = "Other9", username = "another")),
                listOf(listOf(first.path), listOf(duplicate.path, different.path)),
                listOf(listOf("a.jpg"), listOf("b.jpg", "c.jpg")), "root")
            val entries = mutableMapOf<String, ByteArray>()
            java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use { zip ->
                while (true) { val entry = zip.nextEntry ?: break; entries[entry.name] = zip.readBytes() }
            }
            assertEquals(2, entries.keys.count { it.endsWith(".jpg") })
            assertTrue(entries.containsKey("root/user.name/Code123/a.jpg"))
            assertTrue(entries.containsKey("root/another/Other9/c.jpg"))
            val manifest = org.json.JSONObject(entries.getValue("root/manifest.json").toString(Charsets.UTF_8)).getJSONArray("posts")
            assertEquals("user.name/Code123/a.jpg", manifest.getJSONObject(0).getJSONArray("files").getString(0))
            assertEquals("another/Other9/c.jpg", manifest.getJSONObject(1).getJSONArray("files").getString(1))
            assertEquals(manifest.getJSONObject(0).getJSONArray("files").getString(0),
                manifest.getJSONObject(1).getJSONArray("files").getString(0))
        } finally { directory.deleteRecursively() }
    }

    @Test fun `packing a large file checks cancellation within bounded chunks`() {
        val media = java.io.File.createTempFile("zip-cancel", ".jpg")
        try {
            media.writeBytes(ByteArray(2 * 1024 * 1024) { (it % 251).toByte() })
            var checks = 0
            try {
                Packagers.writeZip(java.io.ByteArrayOutputStream(), listOf(post()),
                    listOf(listOf(media.path)), listOf(listOf("image.jpg")), "root", checkActive = {
                        if (++checks == 4) throw kotlinx.coroutines.CancellationException("Paused")
                    })
                org.junit.Assert.fail("Packing ignored pause")
            } catch (_: kotlinx.coroutines.CancellationException) { assertEquals(4, checks) }
        } finally { media.delete() }
    }

}
