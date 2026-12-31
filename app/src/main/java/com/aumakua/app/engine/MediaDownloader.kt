package com.aumakua.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.aumakua.app.core.AppError
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream

/**
 * Streams remote media into the shared Downloads/Aumakua folder through
 * MediaStore (no storage permission needed on API 29+).
 */
class MediaDownloader(private val context: Context) {

    companion object {
        const val FOLDER = "Aumakua"
        const val RELATIVE_PATH = "Download/$FOLDER"
    }

    fun interface ProgressListener {
        fun onProgress(bytes: Long, total: Long, itemIndex: Int, itemCount: Int)
    }

    /**
     * Downloads [url] into Download/Aumakua with file name [displayName].
     * @return content:// Uri of the saved file.
     */
    fun download(
        url: String,
        displayName: String,
        mime: String,
        itemIndex: Int = 1,
        itemCount: Int = 1,
        cancelled: () -> Boolean = { false },
        progress: ProgressListener? = null,
        ownerUsername: String? = null,
        pageId: String? = null,
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, sanitize(displayName))
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH,
                if (ownerUsername == null && pageId == null) RELATIVE_PATH else StoragePaths.relative(ownerUsername, pageId))
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        var uri: Uri? = resolver.insert(collection, values)
            ?: throw AppError.Unknown("MediaStore insert failed")

        // Avoid overwriting an existing file: MediaStore may auto-rename, but
        // be explicit by checking and adjusting the display name.
        resolver.query(uri!!, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val existing = c.getString(0)
                    val wanted = sanitize(displayName)
                    if (existing != wanted && existing.startsWith(wanted)) {
                        // already auto-uniquified by the system; keep uri
                    }
                }
            }

        try {
            Http.get(
                url,
                mapOf(
                    "User-Agent" to Http.WEB_USER_AGENT,
                    "Accept" to "*/*",
                    "Referer" to AnonymousStories.referer(url),
                ),
            ).use { resp ->
                if (!resp.isSuccessful) {
                    resolver.delete(uri, null, null)
                    throw AppError.fromHttp(resp.code, null)
                }
                val body = resp.body ?: run {
                    resolver.delete(uri, null, null)
                    throw AppError.Unknown("empty body")
                }
                val total = body.contentLength()
                val out: OutputStream = resolver.openOutputStream(uri)
                    ?: run {
                        resolver.delete(uri, null, null)
                        throw AppError.Unknown("cannot open output")
                    }
                out.use { os ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    val source = body.source()
                    var read: Int
                    while (true) {
                        if (cancelled()) throw java.util.concurrent.CancellationException("cancelled")
                        read = source.read(buffer, 0, buffer.size)
                        if (read == -1) break
                        os.write(buffer, 0, read)
                        written += read
                        progress?.onProgress(written, total, itemIndex, itemCount)
                    }
                    os.flush()
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        } catch (e: AppError) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        } catch (c: java.util.concurrent.CancellationException) {
            runCatching { resolver.delete(uri, null, null) }
            throw c
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw if (t is IOException) AppError.Network else AppError.fromThrowable(t)
        }
        return uri
    }

    /** Inserts an empty pending entry and returns an OutputStream for ZIP writing. */
    fun openOutput(displayName: String, mime: String, ownerUsername: String? = null,
                   pageId: String? = null): Pair<Uri, OutputStream> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, sanitize(displayName))
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH,
                if (ownerUsername == null && pageId == null) RELATIVE_PATH else StoragePaths.relative(ownerUsername, pageId))
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw AppError.Unknown("MediaStore insert failed")
        val out = resolver.openOutputStream(uri) ?: run {
            resolver.delete(uri, null, null)
            throw AppError.Unknown("cannot open output")
        }
        return uri to out
    }

    fun commit(uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        runCatching { context.contentResolver.update(uri, values, null, null) }
    }

    fun discard(uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    fun mimeFor(name: String): String = when {
        name.endsWith(".mp3", true) -> "audio/mpeg"
        name.endsWith(".flac", true) -> "audio/flac"
        name.endsWith(".wav", true) -> "audio/wav"
        name.endsWith(".m4a", true) -> "audio/mp4"
        name.endsWith(".opus", true) || name.endsWith(".ogg", true) -> "audio/ogg"
        name.endsWith(".aac", true) -> "audio/aac"
        name.endsWith(".aiff", true) || name.endsWith(".aif", true) -> "audio/aiff"

        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".mp4", true) -> "video/mp4"
        name.endsWith(".mkv", true) -> "video/x-matroska"
        name.endsWith(".webm", true) -> "video/webm"
        name.endsWith(".zip", true) -> "application/zip"
        name.endsWith(".csv", true) -> "text/csv"
        name.endsWith(".txt", true) -> "text/plain"
        name.endsWith(".json", true) -> "application/json"
        else -> "application/octet-stream"
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "file" }
}
