package com.aumakua.app.work

import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Checks the public GitHub Releases of the app repository and downloads the
 * APK. No token is embedded in the app — only public API access is used.
 */
object UpdateChecker {

    data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
        /** Hex SHA-256 of the APK, taken from the release body or .sha256 asset. */
        val sha256: String?,
        val prerelease: Boolean,
    )

    fun latestRelease(repo: String): Release {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Aumakua-Updater")
            .get()
            .build()
        com.aumakua.app.engine.Http.client.newCall(req).execute().use { resp ->
            val body = resp.body?.string() ?: ""
            if (resp.code == 404) throw IllegalArgumentException("404")
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v")
            val notes = json.optString("body")
            val assets = json.optJSONArray("assets")
                ?: throw java.io.IOException("no assets")
            val apkName = selectApkName((0 until assets.length()).map {
                assets.getJSONObject(it).optString("name")
            }, tag, android.os.Build.SUPPORTED_ABIS.toList())
                ?: throw java.io.IOException("no compatible apk asset")
            val apkUrl = (0 until assets.length()).map { assets.getJSONObject(it) }
                .first { it.optString("name") == apkName }.getString("browser_download_url")
            // Checksum: "SHA256: <hex>" line in the body, else a .sha256 asset.
            var sha = if (apkName == "Aumakua-v$tag.apk") Regex("""SHA256:\s*([a-fA-F0-9]{64})""").find(notes)
                ?.groupValues?.get(1) else null
            if (sha == null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name") == "$apkName.sha256") {
                        sha = fetchText(a.optString("browser_download_url"))
                            ?.trim()
                            ?.substringBefore(' ')
                            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
                    }
                }
            }
            return Release(
                version = tag,
                notes = notes,
                apkUrl = apkUrl,
                apkName = apkName!!,
                sha256 = sha,
                prerelease = json.optBoolean("prerelease", false),
            )
        }
    }

    internal fun selectApkName(names: List<String>, tag: String, supportedAbis: List<String>): String? {
        for (abi in supportedAbis) {
            val name = "Aumakua-v$tag-$abi.apk"
            if (name in names) return name
        }
        // Backward compatibility with older universal releases, never another ABI's APK.
        return "Aumakua-v$tag.apk".takeIf { it in names }
    }

    private fun fetchText(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "Aumakua-Updater").build()
        return try {
            com.aumakua.app.engine.Http.client.newCall(req).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** True when [remote] is strictly newer than [current] (x.y.z compare). */
    fun compare(remote: Release, current: String): Boolean =
        isNewer(remote.version, current)

    fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.split('.')
            .map { it.toIntOrNull() ?: 0 }
            .let { if (it.size >= 3) it else it + List(3 - it.size) { 0 } }
        val a = parts(remote)
        val b = parts(current)
        for (i in 0 until 3) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    fun download(
        repo: String,
        release: Release,
        target: File,
        onProgress: (Int) -> Unit,
    ) {
        val req = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "Aumakua-Updater")
            .get()
            .build()
        com.aumakua.app.engine.Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw java.io.IOException("empty body")
            val total = body.contentLength()
            target.parentFile?.mkdirs()
            target.outputStream().use { out ->
                val src = body.source()
                val buf = ByteArray(64 * 1024)
                var written = 0L
                var lastPct = -1
                while (true) {
                    val n = src.read(buf, 0, buf.size)
                    if (n == -1) break
                    out.write(buf, 0, n)
                    written += n
                    if (total > 0) {
                        val pct = ((written * 100) / total).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct.coerceIn(0, 100))
                        }
                    }
                }
            }
            onProgress(100)
        }
    }
}
