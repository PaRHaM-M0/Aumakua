package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Public third-party viewer, NOT an Instagram session API. Never receives SessionStore.
 * Protocol independently implemented after reviewing MIT skyhong2002/chumei.
 * Live original MP4/JPEG transfers verified in CI 49175457559. Not a highlight API.
 */
class AnonymousStories(
    private val base: String = "https://insta-stories-viewer.com",
    private val request: (Request) -> Response = { client.newCall(it).execute() },
) {
    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
        const val ORIGIN = "https://insta-stories-viewer.com/"
        fun isProxy(url: String?): Boolean = runCatching {
            val u = url?.toHttpUrl() ?: return false
            u.isHttps && u.host == "cdn.iqsaved.com" && u.port == 443 &&
                u.username.isEmpty() && u.password.isEmpty() && u.encodedPath == "/img2.php"
        }.getOrDefault(false)
        fun referer(url: String?): String = if (isProxy(url)) ORIGIN else "https://www.instagram.com/"

        /** The server returns opaque media handles, not necessarily URLs. Never decode them. */
        internal fun mediaUrl(value: String?): String? {
            val v = value?.takeUnless { it.isBlank() || it == "null" } ?: return null
            if (v.length > 20000) throw AppError.PublicAccessBlocked("viewer-media-size")
            if (v.startsWith("https://")) {
                val u = v.toHttpUrl()
                if (u.username.isNotEmpty() || u.password.isNotEmpty() || u.port != 443 ||
                    !(u.host == "cdn.iqsaved.com" || u.host.endsWith(".cdninstagram.com") || u.host.endsWith(".fbcdn.net")))
                    throw AppError.PublicAccessBlocked("viewer-media-origin")
                return u.toString()
            }
            if (v.contains("://") || v.startsWith("//")) throw AppError.PublicAccessBlocked("viewer-media-origin")
            return "https://cdn.iqsaved.com/img2.php".toHttpUrl().newBuilder().addQueryParameter("url", v).build().toString()
        }

        internal fun parse(data: JSONObject, expectedUsername: String? = null): List<SessionApi.StoryItem> {
            if (data.optString("status") != "success") throw AppError.PublicAccessBlocked("viewer-unavailable")
            val user = data.optJSONObject("user") ?: throw AppError.PublicAccessBlocked("viewer-user")
            if (expectedUsername != null &&
                (!user.optString("username").equals(expectedUsername, ignoreCase = true) || user.opt("is_private") !is Boolean))
                throw AppError.PublicAccessBlocked("viewer-owner-or-privacy")
            if (user.optBoolean("is_private", false)) throw AppError.PrivateContent
            val reels = user.optJSONArray("reels") ?: throw AppError.PublicAccessBlocked("viewer-reels")
            if (reels.length() > 500) throw AppError.PublicAccessBlocked("viewer-size")
            return (0 until reels.length()).map { index ->
                val reel = reels.getJSONObject(index)
                val rawId = reel.optString("id")
                if (!rawId.matches(Regex("[A-Za-z0-9_-]{1,100}"))) throw AppError.PublicAccessBlocked("viewer-id")
                // Live provider IDs are short opaque labels, NOT Instagram media IDs.
                // Do not base64-convert them or fabricate a canonical /stories/<id> link.
                val numeric = rawId.matches(Regex("[0-9]{1,24}(?:_[0-9]{1,24})?"))
                val filename = reel.optString("video_url_filename").takeIf { reel.optBoolean("is_video") }
                    ?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,256}")) }
                    ?: reel.optString("display_url_filename").takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,256}")) }
                val identity = filename ?: reel.optString("video_url").takeIf { it.isNotBlank() && it != "null" }
                    ?: reel.optString("display_url")
                val providerKey = if (numeric) null else java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
                val id = if (numeric) rawId else "viewer:$providerKey"
                val video = reel.optBoolean("is_video")
                val image = mediaUrl(reel.optString("display_url").takeUnless { it.isBlank() || it == "null" }
                    ?: reel.optString("thumbnail_src"))
                val rendition = mediaUrl(reel.optString("video_url"))
                if ((video && rendition == null) || (!video && image == null)) throw AppError.PublicAccessBlocked("viewer-rendition")
                SessionApi.StoryItem(id, reel.optLong("taken_at").takeIf { it > 0 }, video, image,
                    rendition.takeIf { video }, reel.optLong("expiring_at").takeIf { it > 0 }, providerKey)
            }.distinctBy { it.mediaId }
        }
    }

    fun stories(username: String): List<SessionApi.StoryItem> {
        if (LinkParser.looksLikeUsername(username) != username) throw AppError.InvalidLink("viewer-username")
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90)
        fun exchange(path: String, body: String? = null): String {
            if (System.nanoTime() > deadline) throw AppError.Network
            val builder = Request.Builder().url(base + path).header("User-Agent", Http.WEB_USER_AGENT)
                .header("Accept", "application/json,text/plain,*/*").header("Origin", base).header("Referer", "$base/$username/")
            if (body == null) builder.get() else builder.post(body.toRequestBody("text/plain;charset=UTF-8".toMediaType()))
            request(builder.build()).use { response ->
                if (response.code == 429) throw AppError.RateLimited
                if (!response.isSuccessful) throw AppError.PublicAccessBlocked("viewer-http-${response.code}")
                val source = response.body?.source() ?: throw AppError.Network
                val buffer = okio.Buffer()
                while (buffer.size <= 2_000_000L) {
                    if (source.read(buffer, minOf(8192L, 2_000_001L - buffer.size)) == -1L) break
                }
                if (buffer.size > 2_000_000L) throw AppError.PublicAccessBlocked("viewer-size")
                return buffer.readUtf8()
            }
        }
        try {
            val token = JSONObject(exchange("/connect/")).getString("token")
            if (token.length !in 1..2048) throw AppError.PublicAccessBlocked("viewer-token")
            val root = "/socket.io/?EIO=4&transport=polling"
            val handshake = exchange(root)
            if (!handshake.startsWith("0")) throw AppError.PublicAccessBlocked("viewer-handshake")
            val sid = JSONObject(handshake.substring(1)).getString("sid")
            if (!sid.matches(Regex("[a-zA-Z0-9_-]{1,256}"))) throw AppError.PublicAccessBlocked("viewer-session")
            val path = "$root&sid=$sid"
            exchange(path, "40")
            exchange(path)
            val args = JSONObject().put("username", username).put("date", System.currentTimeMillis())
                .put("token", token).put("serverType", "stories")
            exchange(path, "42" + JSONArray().put("search").put(args).toString())
            repeat(6) {
                for (packet in exchange(path).split('\u001e')) {
                    if (packet == "2") { exchange(path, "3"); continue }
                    if (packet == "41") throw AppError.PublicAccessBlocked("viewer-disconnected")
                    if (!packet.startsWith("42")) continue
                    val event = JSONArray(packet.substring(2))
                    if (event.optString(0) == "searchResult") return parse(event.getJSONObject(1).getJSONObject("data"), username)
                }
            }
            throw AppError.PublicAccessBlocked("viewer-timeout")
        } catch (e: AppError) { throw e
        } catch (_: java.io.IOException) { throw AppError.Network
        } catch (_: Exception) { throw AppError.PublicAccessBlocked("viewer-protocol") }
    }
}
