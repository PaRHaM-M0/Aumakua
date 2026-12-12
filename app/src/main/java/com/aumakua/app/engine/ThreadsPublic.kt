package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.CookieJar
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.URI

/** Independent public JSON parser. Matches the requested post, not quote/recommendation media.
 * Only returned progressive media is used; no login, private API, proxy or browser injection. */
object ThreadsPublic {
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).build()
    private fun servedUrl(value: String): String? {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        return value.takeIf { uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
            (host.endsWith(".cdninstagram.com") || host.endsWith(".fbcdn.net")) }
    }
    fun parse(html: String, code: String): List<ExternalMedia> {
        var post: JSONObject? = null
        fun visit(value: Any?, depth: Int = 0) {
            if (depth > 80 || post != null) return
            when (value) {
                is JSONObject -> {
                    if (value.optString("code") == code && value.optJSONObject("user") != null &&
                        (value.has("carousel_media") || value.has("video_versions") || value.has("image_versions2"))) {
                        post = value; return
                    }
                    val keys = value.keys()
                    while (keys.hasNext()) visit(value.opt(keys.next()), depth + 1)
                }
                is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i), depth + 1)
            }
        }
        for (script in Regex("<script\\b[^>]*>(.*?)</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(html)) {
            val text = script.groupValues[1].trim()
            val start = text.indexOf('{')
            if (start >= 0) runCatching { JSONTokener(text.substring(start)).nextValue() }.getOrNull()?.let { visit(it) }
        }
        val node = post ?: throw AppError.ExternalAccessBlocked("threads-post-json-unavailable")
        val owner = node.optJSONObject("user")!!.optString("username")
        val title = node.optJSONObject("caption")?.optString("text").orEmpty()
        val children = node.optJSONArray("carousel_media")?.let { array ->
            (0 until array.length()).map { array.getJSONObject(it) }
        } ?: listOf(node)
        return children.mapIndexed { index, child ->
            val videos = child.optJSONArray("video_versions")?.let { array ->
                (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let { video ->
                    servedUrl(video.optString("url"))?.let { url -> VideoVariant(url, video.optInt("width"), video.optInt("height"), null) }
                } }
            }.orEmpty()
            val images = child.optJSONObject("image_versions2")?.optJSONArray("candidates")
            val image = images?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .filter { servedUrl(it.optString("url")) != null }
                .maxByOrNull { it.optLong("width").coerceIn(0, 100_000) * it.optLong("height").coerceIn(0, 100_000) }
                ?.optString("url") }
            if (videos.isEmpty() && image == null) throw AppError.ExternalAccessBlocked("threads-media-unavailable")
            ExternalMedia(child.optString("pk").ifBlank { "$code:$index" }, title.ifBlank { code }, owner, image,
                videos.mapIndexed { i, v -> ExternalFormat("$i", v.width, v.height, 0, "progressive", "unknown") },
                hasAudio = false, isVideo = videos.isNotEmpty(), directUrl = image, directVariants = videos, caption = title.takeIf { it.isNotBlank() })
        }
    }
    fun resolve(url: String): List<ExternalMedia> {
        val code = URI(url).path.trimEnd('/').substringAfterLast('/')
        var current = url
        repeat(6) {
            val request = Request.Builder().url(current).header("User-Agent", Http.WEB_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Sec-Fetch-Mode", "navigate").build()
            client.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    val target = response.header("Location")?.let { response.request.url.resolve(it)?.toString() }
                        ?: throw AppError.ExternalAccessBlocked("threads-redirect")
                    val next = ServiceLinks.parse(target)
                    if (next?.service != ServiceLinks.Service.THREADS ||
                        URI(next.url).path.trimEnd('/').substringAfterLast('/') != code)
                        throw AppError.ExternalAccessBlocked("threads-redirect-or-login")
                    current = next.url
                } else {
                    if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
                    val body = response.body ?: throw AppError.Network
                    val bytes = body.byteStream().readBytesLimited(8 * 1024 * 1024)
                    return parse(bytes.toString(Charsets.UTF_8), code)
                }
            }
        }
        throw AppError.ExternalAccessBlocked("threads-redirect-limit")
    }
    private fun java.io.InputStream.readBytesLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (out.size() + count > max) throw AppError.ExternalAccessBlocked("threads-page-too-large")
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
    suspend fun download(item: ExternalMedia, edge: Int?, directory: File, progress: (Float) -> Unit): File {
        val variants = item.directVariants.filter { edge == null || minOf(it.width, it.height) == edge }
        val url = if (item.isVideo) variants.maxByOrNull { it.width.toLong() * it.height }?.url
            else item.directUrl
        if (url == null || servedUrl(url) == null) throw AppError.ExternalAccessBlocked("threads-quality-unavailable")
        val file = File(directory, if (item.isVideo) "media.mp4" else "media.jpg")
        val job = currentCoroutineContext()
        client.newCall(Request.Builder().url(url).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Referer", "https://www.threads.com/").build()).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            body.byteStream().use { input -> file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    job.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count); written += count
                    if (body.contentLength() > 0) progress(written.toFloat() / body.contentLength())
                }
            } }
        }
        if (file.length() == 0L) throw AppError.Network
        return file
    }
}
