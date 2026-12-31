package com.aumakua.app.engine

import com.aumakua.app.core.DateTimeFormat
import com.aumakua.app.core.SettingsRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds ZIP archives and metadata sidecars for downloads.
 * Pure logic — unit tested (manifest CSV/JSON escaping, naming).
 */
object Packagers {

    data class ItemFile(val postIndex: Int, val itemIndex: Int, val fileName: String, val path: String)

    /** Sanitizes a string for use inside file names. */
    fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_")
            .trim('_', '.', ' ')
        return cleaned.ifBlank { "file" }
    }

    /** Extension guess from URL path (fallback by mime). */
    fun extensionFor(url: String?, isVideo: Boolean): String {
        val path = url?.substringBefore('?')?.substringAfterLast('/', "") ?: ""
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "mp4", "mov" -> if (ext == "mov") "mp4" else ext
            else -> if (isVideo) "mp4" else "jpg"
        }
    }

    fun mimeForExtension(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    /** File name for one media item: <page>_<code>_<nn>.<ext> */
    fun mediaFileName(
        page: String,
        code: String?,
        index: Int,
        isVideo: Boolean,
        url: String?,
    ): String {
        val ext = extensionFor(url, isVideo)
        val base = sanitizeFileName(
            listOf(page.ifBlank { "post" }, code ?: "media", "%02d".format(index))
                .joinToString("_"),
        )
        return "$base.$ext"
    }

    /** ZIP root folder: Aumakua_<date>_<page>_<id> */
    fun zipRootName(
        page: String,
        id: String?,
        epochMillis: Long,
        calendar: SettingsRepository.CalendarType,
        locale: Locale,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val date = when (calendar) {
            SettingsRepository.CalendarType.JALALI -> {
                val j = DateTimeFormat.epochToJalali(epochMillis, timeZone)
                "%04d-%02d-%02d".format(Locale.ROOT, j.year, j.month, j.day)
            }
            SettingsRepository.CalendarType.GREGORIAN -> {
                SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
                    this.timeZone = timeZone
                }.format(Date(epochMillis))
            }
        }
        val safePage = sanitizeFileName(page.ifBlank { "collection" })
        val safeId = sanitizeFileName(id ?: "all")
        return sanitizeFileName("Aumakua_${date}_${safePage}_$safeId")
    }

    /** File name for a ZIP: <root>.zip */
    fun zipFileName(rootName: String): String = "$rootName.zip"

    // ------------------------------------------------------------------
    // caption.txt
    // ------------------------------------------------------------------

    fun captionText(post: PostInfo): String = post.caption ?: ""

    // ------------------------------------------------------------------
    // manifest.csv (RFC 4180 quoting)
    // ------------------------------------------------------------------

    val CSV_HEADER = listOf(
        "index", "media_id", "shortcode", "url", "type", "page", "page_url",
        "published_at", "received_at", "likes", "comments", "location",
        "tagged_users", "hashtags", "file_names", "caption_file",
    )

    fun csvEscape(value: String?): String {
        val v = value ?: return ""
        return if (v.contains(',') || v.contains('"') || v.contains('\n') || v.contains('\r')) {
            "\"" + v.replace("\"", "\"\"") + "\""
        } else {
            v
        }
    }

    fun manifestCsv(posts: List<PostInfo>, fileNames: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append(CSV_HEADER.joinToString(",")).append("\r\n")
        posts.forEachIndexed { i, p ->
            val row = listOf(
                (i + 1).toString(),
                p.mediaId ?: "",
                p.shortcode ?: "",
                p.permalink,
                p.type.name,
                p.ownerUsername,
                p.ownerUrl,
                p.takenAt?.toString() ?: "",
                p.receivedAt.toString(),
                p.likeCount?.toString() ?: "",
                p.commentCount?.toString() ?: "",
                p.location ?: "",
                p.taggedUsers.joinToString(";") { it.username },
                p.hashtags.joinToString(";"),
                fileNames.getOrNull(i)?.joinToString(";") ?: "",
                captionFileName(i, posts.size),
            )
            sb.append(row.joinToString(",") { csvEscape(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun captionFileName(index: Int, total: Int): String =
        "${index + 1}.txt"

    /** Legacy display helper retained for reading old naming expectations. New archives use the
     * exact DownloadNames.media basename used by a separate-file export. */
    fun zipMediaFileName(postIndex: Int, itemIndex: Int, itemCount: Int, original: String): String {
        val stem = if (itemCount > 1) "${postIndex + 1}_${itemIndex + 1}" else "${postIndex + 1}"
        return "$stem.${original.substringAfterLast('.', "bin")}"
    }

    private fun zipRootSegment(name: String): String {
        require(name.isNotBlank() && '/' !in name && '\\' !in name) { "ZIP root must be a single directory name" }
        return sanitizeFileName(name).take(120)
    }

    private fun zipLeaf(name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
            "ZIP media name must be a single file name"
        }
        val safe = sanitizeFileName(name)
        require(safe.substringAfterLast('.', "").matches(Regex("[A-Za-z0-9]{2,8}"))) {
            "ZIP media name must have a safe extension"
        }
        return safe
    }

    // ------------------------------------------------------------------
    // manifest.json
    // ------------------------------------------------------------------

    fun manifestJson(
        posts: List<PostInfo>,
        fileNames: List<List<String>>,
        generatedAt: Long = System.currentTimeMillis(),
    ): String {
        val root = JSONObject()
        root.put("app", "Aumakua")
        root.put("generated_at", generatedAt)
        root.put("post_count", posts.size)
        val arr = JSONArray()
        posts.forEachIndexed { i, p ->
            arr.put(
                JSONObject().apply {
                    put("index", i + 1)
                    putOpt("media_id", p.mediaId)
                    putOpt("shortcode", p.shortcode)
                    put("url", p.permalink)
                    put("type", p.type.name)
                    put("page", p.ownerUsername)
                    put("page_url", p.ownerUrl)
                    putOpt("published_at", p.takenAt)
                    put("received_at", p.receivedAt)
                    putOpt("likes", p.likeCount)
                    putOpt("comments", p.commentCount)
                    putOpt("location", p.location)
                    put(
                        "tagged_users",
                        JSONArray(p.taggedUsers.map { it.username }),
                    )
                    put("hashtags", JSONArray(p.hashtags))
                    put("files", JSONArray(fileNames.getOrNull(i) ?: emptyList<String>()))
                    put("caption_file", captionFileName(i, posts.size))
                    putOpt("caption", p.caption)
                    put("item_count", p.items.size)
                },
            )
        }
        root.put("posts", arr)
        return root.toString(2)
    }

    // ------------------------------------------------------------------
    // ZIP writing
    // ------------------------------------------------------------------

    /**
     * Packs downloaded files + metadata into a ZIP on [out].
     * @param posts one entry per post
     * @param files files[i] = downloaded file paths for posts[i] (item order)
     * @param fileNames fileNames[i] = final names for those files (same order)
     */
    fun writeZip(
        out: OutputStream,
        posts: List<PostInfo>,
        files: List<List<String>>,
        fileNames: List<List<String>>,
        rootName: String,
        exportNotes: String? = null,
        checkActive: () -> Unit = {},
    ) {
        require(posts.size == files.size && posts.size == fileNames.size)
        // ZIP and separate-file exports share the same basename and owner/page directory
        // contract. Deduplicate actual bytes, not filenames or signed CDN addresses; every
        // manifest item points to the one canonical archive entry when bytes repeat.
        val safeRoot = zipRootSegment(rootName)
        val canonical = mutableMapOf<String, String>()
        val pathHashes = mutableMapOf<String, String>()
        val archivePaths = fileNames.mapIndexed { pi, names ->
            require(names.size == files[pi].size)
            val postFolder = "${StoragePaths.owner(posts[pi].ownerUsername)}/${StoragePaths.pageId(DownloadNames.pageId(posts[pi]))}"
            names.mapIndexed { ii, name ->
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                java.io.File(files[pi][ii]).inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { checkActive(); val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                canonical[hash] ?: run {
                    val path = "$postFolder/${zipLeaf(name)}"
                    val previousHash = pathHashes[path]
                    require(previousHash == null || previousHash == hash) {
                        "Different media bytes resolve to the same canonical ZIP path"
                    }
                    pathHashes[path] = hash
                    canonical[hash] = path
                    path
                }
            }
        }
        ZipOutputStream(out.buffered()).use { zip ->
            // Media files
            val written = mutableSetOf<String>()
            files.forEachIndexed { pi, paths ->
                paths.forEachIndexed media@ { fi, path ->
                    val name = archivePaths[pi][fi]
                    if (!written.add(name)) return@media
                    zip.putNextEntry(ZipEntry("$safeRoot/$name"))
                    java.io.File(path).inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            zip.write(buffer, 0, size)
                        }
                    }
                    zip.closeEntry()
                }
            }
            // Captions
            posts.forEachIndexed { i, p ->
                checkActive()
                zip.putNextEntry(ZipEntry("$safeRoot/${captionFileName(i, posts.size)}"))
                zip.write(captionText(p).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            // Manifests
            checkActive()
            zip.putNextEntry(ZipEntry("$safeRoot/manifest.csv"))
            zip.write(manifestCsv(posts, archivePaths).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("$safeRoot/manifest.json"))
            zip.write(manifestJson(posts, archivePaths).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            if (!exportNotes.isNullOrBlank()) {
                zip.putNextEntry(ZipEntry("$safeRoot/export-notes.txt"))
                zip.write(exportNotes.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    /**
     * Metadata sidecars for a batch of separately-downloaded files:
     * one shared manifest.csv + manifest.json plus a per-post caption file
     * named `<page>_<code>_caption.txt` (collision-free across posts).
     */
    fun batchSidecars(
        posts: List<PostInfo>,
        fileNames: List<String>,
        batchName: String,
    ): List<Pair<String, ByteArray>> {
        val out = mutableListOf<Pair<String, ByteArray>>()
        out.add(
            "${sanitizeFileName(batchName)}_manifest.csv" to
                manifestCsv(posts, fileNames.map { listOf(it) })
                    .toByteArray(Charsets.UTF_8),
        )
        out.add(
            "${sanitizeFileName(batchName)}_manifest.json" to
                manifestJson(posts, fileNames.map { listOf(it) })
                    .toByteArray(Charsets.UTF_8),
        )
        posts.forEachIndexed { i, p ->
            if (p.caption.isNullOrBlank()) return@forEachIndexed
            val base = sanitizeFileName(
                listOf(p.ownerUsername.ifBlank { "post" }, p.shortcode ?: "caption")
                    .joinToString("_"),
            )
            out.add("${base}_caption.txt" to captionText(p).toByteArray(Charsets.UTF_8))
        }
        return out
    }
}
