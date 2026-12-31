package com.aumakua.app.engine

import com.aumakua.app.core.AppError
import okhttp3.CookieJar
import okhttp3.Request
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/** RSS is an explicit image-feed export, never proof of all mixed-media board content. */
object PinterestRss {
    data class Entry(val pin: String, val image: String)
    data class Feed(val title: String, val listed: Int, val entries: List<Entry>) {
        val missing: Int get() = listed - entries.size
    }
    private val client = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).build()

    internal fun rssUrl(board: ServiceLinks.Link): String {
        require(ServiceLinks.isPinterestBoard(board))
        return "https://www.pinterest.com/" + URI(board.url).path.trim('/') + ".rss"
    }

    internal fun unescape(text: String): String {
        var result = text
        repeat(3) {
            result = Regex("&(?:amp|quot|apos|lt|gt|#[0-9]+|#x[0-9a-fA-F]+);").replace(result) { match ->
                when (val value = match.value) {
                    "&amp;" -> "&"; "&quot;" -> "\""; "&apos;" -> "'"; "&lt;" -> "<"; "&gt;" -> ">"
                    else -> runCatching {
                        val raw = value.removePrefix("&#").removeSuffix(";")
                        val code = if (raw.startsWith("x")) raw.drop(1).toInt(16) else raw.toInt()
                        if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else value
                    }.getOrDefault(value)
                }
            }
        }
        return result
    }

    internal fun imageUrl(url: String): Boolean = runCatching {
        val parsed = URI(url)
        parsed.scheme == "https" && parsed.host == "i.pinimg.com" && parsed.userInfo == null && parsed.port == -1
    }.getOrDefault(false)

    /** RSS serves opaque guest pin links too. They identify already-served images;
     * they are NOT numeric PinResource addresses and must not be sent to that API. */
    internal fun pinUrl(raw: String): String? = runCatching {
        val uri = URI(raw.trim())
        if (uri.scheme != "https" || uri.host !in setOf("www.pinterest.com", "pinterest.com") ||
            uri.userInfo != null || uri.port != -1 ||
            !uri.path.orEmpty().matches(Regex("/pin/(?:[0-9]+|e1_[A-Za-z0-9_-]{16,256})/?"))) return null
        URI("https", null, "www.pinterest.com", -1, uri.path, null, null).toASCIIString()
    }.getOrNull()

    private fun text(node: org.w3c.dom.Node?): String {
        if (node == null) return ""
        if (node.nodeType == org.w3c.dom.Node.TEXT_NODE || node.nodeType == org.w3c.dom.Node.CDATA_SECTION_NODE)
            return node.nodeValue.orEmpty()
        return buildString { for (i in 0 until node.childNodes.length) append(text(node.childNodes.item(i))) }
    }

    fun parse(xml: String): Feed {
        if (xml.length > 4 * 1024 * 1024 || Regex("<!\\s*(DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE).containsMatchIn(xml))
            throw AppError.ExternalAccessBlocked("pinterest-rss-unsafe-xml")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false; isExpandEntityReferences = false }
        // Android and JVM XML factories implement different feature subsets; the lexical
        // DTD/entity rejection above remains mandatory on both platforms.
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val document = try { factory.newDocumentBuilder().parse(InputSource(StringReader(xml))) }
            catch (_: Exception) { throw AppError.ExternalAccessBlocked("pinterest-rss-invalid-xml") }
        if (document.documentElement.tagName != "rss") throw AppError.ExternalAccessBlocked("pinterest-rss-not-feed")
        val channels = document.getElementsByTagName("channel")
        if (channels.length != 1) throw AppError.ExternalAccessBlocked("pinterest-rss-channel")
        val channel = channels.item(0) as org.w3c.dom.Element
        val title = unescape(text(channel.getElementsByTagName("title").item(0))).trim().ifBlank { "Pinterest" }
        val items = channel.getElementsByTagName("item")
        val entries = buildList {
            for (i in 0 until items.length) {
                val item = items.item(i) as org.w3c.dom.Element
                val pin = pinUrl(unescape(text(item.getElementsByTagName("link").item(0)))) ?: continue
                val description = unescape(text(item.getElementsByTagName("description").item(0)))
                val image = Regex("""<img\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .findAll(description).map { it.groupValues[1] }.firstOrNull(::imageUrl)
                    ?: (0 until item.getElementsByTagName("img").length).asSequence().mapNotNull {
                        (item.getElementsByTagName("img").item(it) as? org.w3c.dom.Element)?.getAttribute("src")
                    }.firstOrNull(::imageUrl) ?: continue
                add(Entry(pin, image))
            }
        }
        return Feed(title, items.length, entries)
    }

    fun metadata(board: ServiceLinks.Link): List<ExternalMedia> {
        val request = Request.Builder().url(rssUrl(board)).header("User-Agent", Http.WEB_USER_AGENT).build()
        val feed = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AppError.fromHttp(response.code, null)
            val source = response.body?.source() ?: throw AppError.Network
            if (source.request(4L * 1024 * 1024 + 1)) throw AppError.ExternalAccessBlocked("pinterest-rss-too-large")
            parse(source.readUtf8())
        }
        if (feed.entries.isEmpty()) throw AppError.ExternalAccessBlocked("pinterest-rss-no-images")
        val parts = URI(board.url).path.trim('/').split('/')
        return feed.entries.mapIndexed { index, entry ->
            val id = URI(entry.pin).path.trim('/').substringAfter("pin/")
            ExternalMedia("$id:rss:$index", "${feed.title} · ${index + 1}", parts[0], entry.image,
                emptyList(), false, isVideo = false, directUrl = entry.image, sourceUrl = entry.pin,
                collectionName = feed.title + "_RSS", collectionOwner = parts[0], collectionId = "rss:${parts.joinToString("/")}",
                rssPhoto = true, rssListed = feed.listed, rssMissing = feed.missing,
                metadataSources = mapOf("title" to "pinterest.rss.channel.title+item-index",
                    "owner" to "pinterest.rss.board-path", "cover" to "pinterest.rss.item.description.img-src",
                    "thumbnail" to "pinterest.rss.item.description.img-src",
                    "caption" to "unavailable:pinterest.rss.caption-not-exposed"))
        }
    }
}
