package com.aumakua.app.engine

import android.content.Context
import com.aumakua.app.core.AppError
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.CookieJar
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Lazy native runtime: never initialized on the UI thread. No Instagram credentials, plugins,
 * server, automatic updates, shell interpolation, user-supplied command options or re-encoding. */
object ExternalEngine {
    private val mutex = Mutex()
    private var initialized = false
    private val guest = Http.client.newBuilder().cookieJar(CookieJar.NO_COOKIES).followRedirects(false)
        .followSslRedirects(false).build()

    private fun init(context: Context) {
        if (initialized) return
        YoutubeDL.init(context)
        FFmpeg.init(context)
        val expected = context.assets.open("media-engine/sha256").bufferedReader().use { it.readText().trim() }
        val target = File(context.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
        fun hash(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (!target.isFile || hash(target) != expected) {
            val temp = File(target.parentFile, "aumakua-install.tmp")
            try {
                context.assets.open("media-engine/yt-dlp.zip").use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(hash(temp) == expected) { "Bundled engine integrity check failed" }
                check(temp.renameTo(target)) { "Cannot install bundled engine" }
            } finally { temp.delete() }
        }
        initialized = true
    }

    private fun request(url: String, directPinterest: Boolean = false): YoutubeDLRequest = YoutubeDLRequest(url)
        .addOption("--ignore-config").addOption("--no-plugin-dirs").addOption("--no-playlist")
        .addOption("--no-update").addOption("--no-cache-dir").addOption("--socket-timeout", 25)
        .addOption("--retries", 2).addOption("--fragment-retries", 2)
        .addOption("--use-extractors", if (directPinterest) "generic" else "youtube.*,twitter.*,pinterest.*,tiktok.*,soundcloud")

    private suspend fun execute(request: YoutubeDLRequest, progress: (Float) -> Unit = {}, transfer: Boolean = false, stats: (NativeProgress) -> Unit = {}, activity: () -> Long = { 0L }): String = coroutineScope {
        val id = UUID.randomUUID().toString() // internal only; never a URL, username or shell fragment
        val lastActivity = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime())
        val watchdog = if (transfer) launch {
            var lastDiskActivity = activity()
            while (isActive) {
                delay(1000)
                val diskActivity = activity()
                if (diskActivity != lastDiskActivity) {
                    lastDiskActivity = diskActivity
                    lastActivity.set(android.os.SystemClock.elapsedRealtime())
                }
                if (android.os.SystemClock.elapsedRealtime() - lastActivity.get() > 180_000) {
                    withContext(Dispatchers.IO) { YoutubeDL.destroyProcessById(id) }
                    throw AppError.ExternalAccessBlocked("transfer-stalled")
                }
            }
        } else null
        val work = async(Dispatchers.IO) {
            try { YoutubeDL.execute(request, id, transfer) { percent, _, line ->
                lastActivity.set(android.os.SystemClock.elapsedRealtime())
                val measured = NativeProgress.parse(line)
                if (measured != null) {
                    stats(if (measured.total > 0 && measured.bytes >= measured.total) measured.copy(speed = 0, eta = -1) else measured)
                    progress(measured.fraction)
                } else if (line.startsWith("[Merger]") || line.startsWith("[Fixup")) stats(NativeProgress(0, -1, 0, -1))
                else if (percent >= 0) progress(percent / 100f)
            }.out }
            catch (_: YoutubeDL.CanceledException) { throw CancellationException("Media transfer canceled") }
            catch (e: com.yausername.youtubedl_android.YoutubeDLException) {
                // Upstream errors can contain signed URLs, tokens and request details. Do not persist them.
                throw AppError.ExternalAccessBlocked(ExternalFailure.classify(e.message))
            }
        }
        try { work.await() }
        finally { watchdog?.cancel(); if (!isActive) withContext(NonCancellable + Dispatchers.IO) { YoutubeDL.destroyProcessById(id) } }
    }

    private val redirects = PublicRedirectCache()

    /** Short links resolve through an anonymous client with a bounded same-provider allowlist. */
    @Synchronized private fun normalize(link: ServiceLinks.Link): String {
        var url = link.url
        val host = java.net.URI(url).host
        val short = host in setOf("pin.it", "vm.tiktok.com", "vt.tiktok.com") ||
            link.service == ServiceLinks.Service.TIKTOK && java.net.URI(url).path.startsWith("/t/")
        if (!short) return ServiceLinks.extractionUrl(link)
        redirects.get(link)?.let { return it }
        repeat(6) {
            val response = guest.newCall(okhttp3.Request.Builder().url(url)
                .header("User-Agent", Http.WEB_USER_AGENT).build()).execute()
            response.use {
                if (it.code == 429) throw AppError.RateLimited
                if (it.code !in 300..399) {
                    if (!it.isSuccessful) throw AppError.fromHttp(it.code, null)
                    val canonical = ServiceLinks.parse(url)?.takeIf { target -> target.service == link.service }
                        ?: throw AppError.ExternalAccessBlocked("short-link-target-unrecognized")
                    return ServiceLinks.extractionUrl(canonical).also { target -> redirects.put(link, target) }
                }
                val next = it.header("Location")?.let { location -> it.request.url.resolve(location)?.toString() }
                    ?: throw AppError.InvalidLink(url)
                url = ServiceLinks.redirectUrl(link.service, next)
                    ?: throw AppError.ExternalAccessBlocked("short-link-redirect-unrecognized")
            }
        }
        throw AppError.InvalidLink(link.url)
    }

    private val metadataCache = object : LinkedHashMap<String, Pair<Long, List<ExternalMedia>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<ExternalMedia>>>): Boolean = size > 16
    }
    fun invalidateMetadata() { synchronized(metadataCache) { metadataCache.clear() } }

    suspend fun resolveLink(link: ServiceLinks.Link): ServiceLinks.Link = withContext(Dispatchers.IO) {
        ServiceLinks.parse(normalize(link)) ?: throw AppError.InvalidLink("resolved-content-link")
    }

    suspend fun metadata(context: Context, link: ServiceLinks.Link, rssPhotos: Boolean = false): List<ExternalMedia> = mutex.withLock {
        // Preview, full URL and short URL must share the same successful listing.
        // Keep lookup + fetch under the same lock so simultaneous thumbnail/download
        // requests do not each hit the provider after observing the same cache miss.
        val canonical = withContext(Dispatchers.IO) {
            ServiceLinks.parse(normalize(link)) ?: throw AppError.InvalidLink("resolved-content-link")
        }
        val key = canonical.url + if (rssPhotos) "#rss-photos" else ""
        synchronized(metadataCache) { metadataCache[key]?.takeIf {
            android.os.SystemClock.elapsedRealtime() - it.first < 120_000
        }?.let { return@withLock it.second } }
        val items = if (rssPhotos) withContext(Dispatchers.IO) {
            if (canonical.service != ServiceLinks.Service.PINTEREST || !ServiceLinks.isPinterestBoard(canonical))
                throw AppError.InvalidLink("rss-board-only")
            PinterestRss.metadata(canonical)
        } else resolveMetadata(context, canonical)
        items.also { result ->
            synchronized(metadataCache) { metadataCache[key] = android.os.SystemClock.elapsedRealtime() to result }
        }
    }

    private suspend fun resolveMetadata(context: Context, link: ServiceLinks.Link): List<ExternalMedia> =
        withContext(Dispatchers.IO) {
            if (link.service == ServiceLinks.Service.THREADS) return@withContext ThreadsPublic.resolve(link.url)
            val normalized = normalize(link)
            if (link.service == ServiceLinks.Service.PINTEREST) {
                val resolved = ServiceLinks.parse(normalized) ?: throw AppError.InvalidLink("pinterest-target")
                if (ServiceLinks.isPinterestBoard(resolved)) {
                    PinterestPublic.prepareBoard(resolved)
                    // A small board's public embed is independent of the frequently
                    // refused resource API. Accept only exact owner/path/count coverage.
                    val embed = try { PinterestPublic.widgetRoot(resolved.url) }
                    catch (e: AppError.RateLimited) { throw e }
                    catch (_: Exception) { null }
                    val embedded = if (embed == null) null else try {
                        PinterestBoards.fromPublicEmbed(resolved, embed) { pin ->
                            val target = ServiceLinks.parse(pin) ?: throw AppError.InvalidLink("pinterest-embed-target")
                            val images = if (target.service == ServiceLinks.Service.PINTEREST)
                                try { PinterestPublic.imageMetadata(pin) } catch (_: AppError.NotFound) { null }
                            else null
                            images ?: nativeMetadata(context, target)
                        }
                    } catch (e: AppError.RateLimited) { throw e }
                    catch (_: AppError) { null } // Optional embed data must not preempt full paginated enumeration.
                    embedded?.let { return@withContext it }
                }
                if (ServiceLinks.isPinterestBoard(resolved)) return@withContext PinterestBoards.resolve(resolved,
                    { name, options -> PinterestPublic.resource(name, options) },
                    { pin ->
                        val target = ServiceLinks.parse(pin) ?: throw AppError.InvalidLink("pinterest-embed-target")
                        // Guest BoardFeed varies by network: a pin may omit media entirely.
                        // Ask the image/story-capable resource before the video-only extractor.
                        val detailed = if (target.service == ServiceLinks.Service.PINTEREST)
                            try { PinterestPublic.imageMetadata(target.url) } catch (_: AppError.NotFound) { null }
                        else null
                        detailed ?: nativeMetadata(context, target)
                    },
                    supplement = { boardId, expected, feed ->
                        val pins = PinterestPublic.widgetPins(resolved.url, boardId)
                        if (pins.size.toLong() < expected) throw AppError.ExternalAccessBlocked("pinterest-board-incomplete:expected=$expected:widget=${pins.size}")
                        PinterestBoards.recoverWidget(pins, feed, expected = expected) { pin ->
                            val target = ServiceLinks.parse(pin) ?: throw AppError.InvalidLink("pinterest-embed-target")
                            val image = if (target.service == ServiceLinks.Service.PINTEREST)
                                try { PinterestPublic.imageMetadata(pin) } catch (_: AppError.NotFound) { null }
                            else null
                            image ?: nativeMetadata(context, target)
                        }
                    })
                try { PinterestPublic.imageMetadata(normalized)?.let { return@withContext it } }
                catch (e: AppError.RateLimited) { throw e }
                catch (_: Exception) { /* A resource refusal must not disable the independent video extractor. */ }
            }
            nativeMetadata(context, ServiceLinks.Link(link.service, normalized))
        }

    suspend fun searchSoundCloud(context: Context, query: String): List<MusicSearch.Track> = mutex.withLock {
        withContext(Dispatchers.IO) {
            init(context)
            val link = ServiceLinks.parse(query)?.takeIf { it.service == ServiceLinks.Service.SOUNDCLOUD }
            val target = link?.url ?: "scsearch5:${query.trim().take(300)}"
            val req = YoutubeDLRequest(target).addOption("--ignore-config").addOption("--no-plugin-dirs")
                .addOption("--no-update").addOption("--no-cache-dir").addOption("--socket-timeout", 20)
                .addOption("--retries", 1).addOption("--use-extractors", "soundcloud.*")
                .addOption("--dump-single-json").addOption("--skip-download").addOption("--flat-playlist")
                .addOption("--playlist-end", 5)
            val payload = withTimeout(90_000) { execute(req) }
            if (payload.length > 4 * 1024 * 1024)
                throw AppError.ExternalAccessBlocked("soundcloud-search-response-size")
            val root = JSONObject(payload)
            MusicSearch.parseSoundCloud(if (root.has("entries")) root else
                JSONObject().put("entries", org.json.JSONArray().put(root)))
        }
    }

    private suspend fun nativeMetadata(context: Context, link: ServiceLinks.Link): List<ExternalMedia> {
        val normalized = link.url
            init(context)
            val text = try {
                withTimeout(120_000L) {
                    execute(request(normalized).addOption("--dump-single-json").addOption("--skip-download"))
                }
            } catch (_: TimeoutCancellationException) {
                throw AppError.ExternalAccessBlocked("metadata-timeout")
            }
            val root = runCatching { JSONObject(text) }.getOrElse { throw AppError.ExternalAccessBlocked("invalid-extractor-json") }
            return (if (link.service == ServiceLinks.Service.SOUNDCLOUD) listOf(SoundCloudAudio.parse(root))
                else ExternalMetadata.parse(root)).also { items ->
                if (items.isEmpty()) throw AppError.NotFound
                if (link.service == ServiceLinks.Service.YOUTUBE && items.any { !it.hasAudio })
                    throw AppError.ExternalAccessBlocked("no-audio-format-returned")
            }
    }

    suspend fun download(context: Context, link: ServiceLinks.Link, item: ExternalMedia, edge: Int?,
                         directory: File, stats: (NativeProgress) -> Unit = {}, progress: (Float) -> Unit): File {
        directory.mkdirs()
        // Direct HTTP transfers do not occupy the native-engine lock or wait behind muxing.
        if (link.service == ServiceLinks.Service.THREADS) return withContext(Dispatchers.IO) {
            ThreadsPublic.download(item, edge, directory, progress)
        }
        val servedPinterest = if (link.service == ServiceLinks.Service.PINTEREST && item.isVideo)
            PinterestPublic.servedVideo(item, edge) else null
        if (item.directVariants.isNotEmpty() && link.service == ServiceLinks.Service.PINTEREST && servedPinterest == null)
            throw AppError.ExternalAccessBlocked("pinterest-quality-unavailable")
        val directHls = servedPinterest?.let { java.net.URI(it).path.endsWith(".m3u8", true) } == true
        if (link.service == ServiceLinks.Service.PINTEREST && (!item.isVideo || servedPinterest != null && !directHls)) return withContext(Dispatchers.IO) {
            PinterestPublic.download(item, directory, edge, progress)
        }
        return mutex.withLock { withContext(Dispatchers.IO) {
            init(context)
            val source = item.sourceUrl?.let { ServiceLinks.parse(it) }
            if (!directHls && item.sourceUrl != null && (source == null || source.service != link.service || ServiceLinks.isPinterestBoard(source)))
                throw AppError.ExternalAccessBlocked("invalid-pin-source")
            val embedded = item.embeddedUrl?.let { url -> ServiceLinks.parse(url)?.takeIf {
                link.service == ServiceLinks.Service.PINTEREST && it.service in
                    setOf(ServiceLinks.Service.YOUTUBE, ServiceLinks.Service.X, ServiceLinks.Service.TIKTOK)
            } ?: throw AppError.ExternalAccessBlocked("invalid-pinterest-embed-source") }
            val normalized = if (directHls) servedPinterest!! else normalize(embedded ?: source ?: link)
            val req = request(normalized, directPinterest = directHls).addOption("--no-simulate").addOption("--newline")
                .addOption("--progress").addOption("--no-color").addOption("--progress-template", NativeProgress.TEMPLATE)
                .addOption("--continue").addOption("--part").addOption("--concurrent-fragments", 4)
                .addOption("--no-write-info-json").addOption("--no-write-thumbnail")
                .addOption("--no-write-subs").addOption("--no-write-auto-subs")
                .addOption("--output", File(directory, "media.%(ext)s").absolutePath)
            if (!directHls) req.addOption("--match-filter", "id = ${safeId(item.embeddedId ?: item.id)}")
            if (item.audio != null) {
                val format = item.audio.select(edge)
                req.addOption("--format", format.id).addOption("--embed-metadata")
                // WAV/AIFF do not reliably carry embedded cover art; FLAC preserves
                // the original samples losslessly and supports native tags/artwork.
                if (format.original && format.lossless) req.addOption("--extract-audio").addOption("--audio-format", "flac")
                if (item.thumbnail != null) req.addOption("--embed-thumbnail")
                if (item.audio.lyrics != null) req.addOption("--parse-metadata", "description:" + LyricsCandidate.metadataPattern(item.audio.lyrics!!))
            } else if (item.isVideo) {
                req.addOption("--format", if (directHls) "bestvideo*+bestaudio/best" else ExternalMetadata.selector(edge, item.hasAudio))
                    .addOption("--merge-output-format", "mkv")
            }
            execute(req, progress, transfer = true, stats = stats, activity = {
                directory.listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() + it.lastModified() }
            })
            val files = directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("media.") &&
                it.extension in (if (item.audio != null) setOf("mp3", "m4a", "aac", "opus", "ogg", "flac", "wav", "aiff", "aif")
                else setOf("mp4", "mkv", "webm", "mov", "jpg", "jpeg", "png", "webp", "gif")) }
            if (files.size != 1 || files.single().length() == 0L) throw AppError.ExternalAccessBlocked("incomplete-media-output")
            files.single()
        } }
    }

    private fun safeId(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9_.:-]+")))
        return id
    }

    /** Execute fixed offline smoke commands only; not exposed as a user command API. */
    suspend fun nativeSmoke(context: Context, directory: File): File = mutex.withLock {
        withContext(Dispatchers.IO) {
            init(context)
            directory.mkdirs()
            fun run(binary: String, args: List<String>): String {
                val process = ProcessBuilder(listOf(File(context.applicationInfo.nativeLibraryDir, binary).absolutePath) + args)
                    .redirectErrorStream(true).apply {
                        environment()["LD_LIBRARY_PATH"] = listOf("python", "ffmpeg").joinToString(":") {
                            File(context.noBackupFilesDir, "youtubedl-android/packages/$it/usr/lib").absolutePath
                        }
                    }.start()
                if (!process.waitFor(40, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly(); error("Offline native smoke timed out")
                }
                val output = process.inputStream.bufferedReader().use { it.readText() }
                check(process.exitValue() == 0) { "Offline native smoke failed: ${output.takeLast(2000)}" }
                return output
            }
            check(run("libqjs.so", listOf("-e", "console.log(6 * 7)")).trim() == "42")
            val combined = File(directory, "combined.mp4")
            run("libffmpeg.so", listOf("-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "color=c=black:s=32x32:r=5",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100", "-t", "0.4", "-c:v", "mpeg4", "-c:a", "aac", "-y", combined.absolutePath))
            val video = File(directory, "video.mp4")
            val audio = File(directory, "audio.m4a")
            val merged = File(directory, "merged.mkv")
            run("libffmpeg.so", listOf("-hide_banner", "-loglevel", "error", "-i", combined.absolutePath, "-map", "0:v", "-c", "copy", "-y", video.absolutePath))
            run("libffmpeg.so", listOf("-hide_banner", "-loglevel", "error", "-i", combined.absolutePath, "-map", "0:a", "-c", "copy", "-y", audio.absolutePath))
            run("libffmpeg.so", listOf("-hide_banner", "-loglevel", "error", "-i", video.absolutePath, "-i", audio.absolutePath,
                "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", "-y", merged.absolutePath))
            merged
        }
    }

    /** Exercise yt-dlp's own downloader + FFmpeg merger with generated, app-private files.
     * file:// is enabled ONLY for this fixed offline test, never in production requests. */
    suspend fun offlinePipelineSmoke(context: Context, directory: File): File {
        nativeSmoke(context, directory)
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val video = File(directory, "video.mp4")
                val audio = File(directory, "audio.m4a")
                val fixture = JSONObject().put("id", "offline").put("title", "offline")
                    .put("extractor", "offline-fixture").put("extractor_key", "Generic")
                    .put("formats", org.json.JSONArray(listOf(
                        JSONObject().put("format_id", "video").put("url", video.toURI().toASCIIString())
                            .put("ext", "mp4").put("width", 32).put("height", 32).put("vcodec", "mpeg4").put("acodec", "none"),
                        JSONObject().put("format_id", "audio").put("url", audio.toURI().toASCIIString())
                            .put("ext", "m4a").put("vcodec", "none").put("acodec", "aac")
                    )))
                val source = File(directory, "fixture.json").apply { writeText(fixture.toString()) }
                val output = File(directory, "pipeline.mkv")
                val progressCount = java.util.concurrent.atomic.AtomicInteger()
                execute(YoutubeDLRequest(emptyList()).addOption("--ignore-config").addOption("--no-plugin-dirs")
                    .addOption("--progress").addOption("--newline").addOption("--force-overwrites")
                    .addOption("--progress-template", NativeProgress.TEMPLATE)
                    .addOption("--load-info-json", source.absolutePath).addOption("--enable-file-urls")
                    .addOption("--format", "bv+ba").addOption("--merge-output-format", "mkv")
                    .addOption("--output", output.absolutePath), transfer = true, stats = {
                        if (it.bytes > 0) progressCount.incrementAndGet()
                    })
                check(progressCount.get() > 0) { "Packaged downloader did not emit measurable progress" }
                check(output.isFile && output.length() > 0)
                output
            }
        }
    }

    /** Offline instrumentation hook: real packaged Python and extractors, no network requests. */
    suspend fun runtimeVersion(context: Context): String = mutex.withLock {
        withContext(Dispatchers.IO) { init(context); execute(YoutubeDLRequest(emptyList()).addOption("--version")).trim() }
    }
}
