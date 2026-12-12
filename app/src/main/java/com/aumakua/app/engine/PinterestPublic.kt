package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Public Pin resource, not a board/search scraper. yt-dlp's Pinterest extractor is video-only.
 * Images use the largest URL actually returned by Pinterest, never a guessed /originals/ URL.
 */
object PinterestPublic {
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).build()

    fun imageMetadata(url: String): List<ExternalMedia>? {
        val id = java.net.URI(url).path.substringAfter("/pin/").substringBefore('/').substringAfterLast("--")
        if (!id.matches(Regex("[0-9]+"))) throw AppError.InvalidLink("pinterest-pin-id")
        val options = JSONObject().put("id", id).put("field_set_key", "unauth_react_main_pin")
        val endpoint = "https://www.pinterest.com/resource/PinResource/get/".toHttpUrl().newBuilder()
            .addQueryParameter("data", JSONObject().put("options", options).toString()).build()
        val request = Request.Builder().url(endpoint).header("User-Agent", Http.WEB_USER_AGENT)
            .header("Referer", "https://www.pinterest.com/pin/$id/")
            .header("X-Pinterest-PWS-Handler", "www/[username].js").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            val text = body.byteStream().use { it.readBytesBounded(4 * 1024 * 1024) }.toString(Charsets.UTF_8)
            return parseImages(JSONObject(text).getJSONObject("resource_response").getJSONObject("data"), id)
        }
    }

    internal fun resource(name: String, options: JSONObject): JSONObject {
        require(name in setOf("Board", "BoardFeed"))
        val endpoint = "https://www.pinterest.com/resource/${name}Resource/get/".toHttpUrl().newBuilder()
            .addQueryParameter("data", JSONObject().put("options", options).toString()).build()
        val request = Request.Builder().url(endpoint).header("User-Agent", Http.WEB_USER_AGENT)
            .header("X-Pinterest-PWS-Handler", "www/[username].js").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            val text = body.byteStream().use { it.readBytesBounded(16 * 1024 * 1024) }.toString(Charsets.UTF_8)
            val root = JSONObject(text).optJSONObject("resource_response")
                ?: throw AppError.ExternalAccessBlocked("pinterest-resource-missing")
            if (root.optString("status") == "failure" || root.optString("status") == "error")
                throw AppError.ExternalAccessBlocked("pinterest-resource-denied")
            return root
        }
    }

    internal fun parseImages(data: JSONObject, id: String): List<ExternalMedia>? {
        if (data.optString("id") != id) throw AppError.ExternalAccessBlocked("pinterest-id-mismatch")
        if (data.optJSONObject("videos") != null || data.optJSONObject("story_pin_data") != null ||
            data.optJSONObject("embed")?.optString("src").orEmpty().isNotBlank()) return null
        val images = data.optJSONObject("images") ?: throw AppError.NotFound
        val candidates = images.keys().asSequence().mapNotNull { key -> images.optJSONObject(key) }
            .filter { validImage(it.optString("url")) }
        val image = candidates.maxByOrNull { it.optLong("width").coerceIn(0, 100_000) * it.optLong("height").coerceIn(0, 100_000) } ?: throw AppError.NotFound
        return listOf(ExternalMedia(id = id, title = data.optString("title").ifBlank { "Pinterest $id" },
            owner = data.optJSONObject("closeup_attribution")?.optString("username").orEmpty(),
            thumbnail = image.getString("url"), formats = emptyList(), hasAudio = false, isVideo = false,
            directUrl = image.getString("url"), caption = data.optString("description").takeIf { it.isNotBlank() }))
    }

    private fun validImage(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
            (uri.host == "pinimg.com" || uri.host?.endsWith(".pinimg.com") == true)
    }.getOrDefault(false)

    suspend fun download(item: ExternalMedia, directory: File, progress: (Float) -> Unit): File {
        val url = item.directUrl?.takeIf(::validImage) ?: throw AppError.ExternalAccessBlocked("pinterest-image-origin")
        val job = currentCoroutineContext()
        client.newCall(Request.Builder().url(url).header("User-Agent", Http.WEB_USER_AGENT).build()).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val body = response.body ?: throw AppError.Network
            val ext = when (body.contentType()?.toString()?.substringBefore(';')) {
                "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"
                else -> throw AppError.ExternalAccessBlocked("pinterest-not-image")
            }
            val file = File(directory, "media.$ext")
            body.byteStream().use { input -> file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var written = 0L
                while (true) {
                    job.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count); written += count
                    if (body.contentLength() > 0) progress(written.toFloat() / body.contentLength())
                }
            } }
            if (file.length() == 0L) throw AppError.Network
            return file
        }
    }

    private fun java.io.InputStream.readBytesBounded(maximum: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = read(buffer)
            if (size < 0) return out.toByteArray()
            if (out.size() + size > maximum) throw AppError.ExternalAccessBlocked("pinterest-response-size")
            out.write(buffer, 0, size)
        }
    }
}
