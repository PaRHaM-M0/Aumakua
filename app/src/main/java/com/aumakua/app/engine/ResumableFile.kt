package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Private staging only. A range is appended ONLY with an unchanged strong validator.
 * A server without validators/Range support safely restarts that file, never joins two versions. */
object ResumableFile {
    suspend fun downloadCancellable(client: OkHttpClient, url: String, target: File,
        headers: Map<String, String> = emptyMap(), check: () -> Unit = {},
        acceptContentType: (String?) -> Boolean = { true }, progress: (Long, Long) -> Unit = { _, _ -> }) = coroutineScope {
        val active = java.util.concurrent.atomic.AtomicReference<okhttp3.Call?>(null)
        val context = currentCoroutineContext()
        val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { active.get()?.cancel() }
        }
        try {
            withContext(Dispatchers.IO) {
                download(client, url, target, headers, { context.ensureActive(); check() }, acceptContentType,
                    { call -> active.set(call); context.ensureActive() }, progress)
            }
        } finally { cancellation.cancelAndJoin() }
    }

    fun download(client: OkHttpClient, url: String, target: File, headers: Map<String, String> = emptyMap(),
                 check: () -> Unit = {}, acceptContentType: (String?) -> Boolean = { true }, onCall: (okhttp3.Call) -> Unit = {}, progress: (Long, Long) -> Unit = { _, _ -> }) {
        target.parentFile?.mkdirs()
        val meta = File(target.path + ".resume.json")
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val previous = runCatching { JSONObject(meta.readText()) }.getOrNull()
        val same = previous?.optString("source") == fingerprint
        val validator = previous?.optString("validator").orEmpty()
        val offset = if (same && validator.isNotBlank()) target.length() else 0L
        val req = Request.Builder().url(url).header("Accept-Encoding", "identity")
        headers.forEach { (k, v) -> req.header(k, v) }
        if (offset > 0) req.header("Range", "bytes=$offset-").header("If-Range", validator)
        check()
        val call = client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build().newCall(req.build())
        onCall(call)
        call.execute().use { response ->
            if (response.code == 416 && offset > 0) {
                response.close()
                meta.delete()
                target.delete()
                download(client, url, target, headers, check, acceptContentType, onCall, progress)
                return
            }
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            if (!acceptContentType(body.contentType()?.toString()?.substringBefore(';')))
                throw AppError.ExternalAccessBlocked("unexpected-media-type")
            val etag = response.header("ETag")?.takeUnless { it.startsWith("W/") }
            val currentValidator = etag ?: response.header("Last-Modified").orEmpty()
            val range = response.header("Content-Range")?.let { Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(it) }
            val append = response.code == 206 && offset > 0 && currentValidator == validator &&
                range?.groupValues?.get(1)?.toLongOrNull() == offset
            if (response.code == 206 && !append) throw IOException("Invalid resume range")
            val total = if (append) range!!.groupValues[3].toLong() else body.contentLength()
            val start = if (append) offset else 0L
            if (append && (range!!.groupValues[2].toLong() < offset || total <= offset)) throw IOException("Invalid resume size")
            // Invalidate old metadata before truncation, including on process death.
            meta.delete()
            if (!append) target.outputStream().close()
            meta.writeText(JSONObject().put("source", fingerprint).put("validator", currentValidator).toString())
            var written = start
            progress(written, total)
            body.byteStream().use { input -> target.outputStreamAppend(append).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    check()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    written += count
                    progress(written, total)
                }
            } }
            check()
            if (written == 0L || total >= 0 && written != total) throw IOException("Incomplete media response")
        }
    }
    private fun File.outputStreamAppend(append: Boolean) = java.io.FileOutputStream(this, append)
}
