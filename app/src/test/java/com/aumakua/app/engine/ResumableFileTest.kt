package com.aumakua.app.engine

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class ResumableFileTest {
    @Test fun `continuing one kilobit stream ignores original total and read deadlines`() {
        MockWebServer().use { server ->
            val data = "x".repeat(256)
            server.enqueue(MockResponse().setBody(data).throttleBody(128, 1, java.util.concurrent.TimeUnit.SECONDS))
            val directory = java.nio.file.Files.createTempDirectory("slow-media").toFile()
            try {
                val file = File(directory, "image")
                val client = OkHttpClient.Builder().readTimeout(50, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .callTimeout(100, java.util.concurrent.TimeUnit.MILLISECONDS).build()
                ResumableFile.download(client, server.url("/slow").toString(), file)
                assertEquals(data, file.readText())
            } finally { directory.deleteRecursively() }
        }
    }

    @Test fun `pause preserves bytes and continues only with matching validator and range`() {
        MockWebServer().use { server ->
            val dir = java.nio.file.Files.createTempDirectory("range-test").toFile()
            try {
                val file = File(dir, "media.bin")
                server.enqueue(MockResponse().setHeader("ETag", "\"v1\"").setBody("abcdef"))
                server.start()
                val url = server.url("/image").toString()
                var stopped = false
                try {
                    ResumableFile.download(OkHttpClient(), url, file, check = { if (stopped) throw CancellationException() }) { bytes, _ ->
                        if (bytes > 0) stopped = true
                    }
                    fail("expected pause")
                } catch (_: CancellationException) { }
                assertEquals("abcdef", file.readText())
                // Simulate an earlier network chunk boundary for the range response.
                file.writeText("abc")
                server.enqueue(MockResponse().setResponseCode(206).setHeader("ETag", "\"v1\"")
                    .setHeader("Content-Range", "bytes 3-5/6").setBody("def"))
                ResumableFile.download(OkHttpClient(), url, file)
                assertEquals("abcdef", file.readText())
                server.takeRequest()
                val request = server.takeRequest()
                assertEquals("bytes=3-", request.getHeader("Range"))
                assertEquals("\"v1\"", request.getHeader("If-Range"))
            } finally { dir.deleteRecursively() }
        }
    }
    @Test fun `server ignoring range safely replaces rather than appends`() {
        MockWebServer().use { server ->
            val dir = java.nio.file.Files.createTempDirectory("replace-test").toFile()
            try {
                server.enqueue(MockResponse().setHeader("ETag", "\"v1\"").setBody("old"))
                server.enqueue(MockResponse().setHeader("ETag", "\"v2\"").setBody("replacement"))
                server.start()
                val url = server.url("/image").toString()
                val file = File(dir, "media.bin")
                ResumableFile.download(OkHttpClient(), url, file)
                ResumableFile.download(OkHttpClient(), url, file)
                assertEquals("replacement", file.readText())
            } finally { dir.deleteRecursively() }
        }
    }
    @Test fun `invalid range cannot corrupt partial file`() {
        MockWebServer().use { server ->
            val dir = java.nio.file.Files.createTempDirectory("invalid-range").toFile()
            try {
                server.enqueue(MockResponse().setHeader("ETag", "\"v1\"").setBody("abc"))
                server.enqueue(MockResponse().setResponseCode(206).setHeader("ETag", "\"v1\"")
                    .setHeader("Content-Range", "bytes 0-2/6").setBody("xyz"))
                server.start()
                val file = File(dir, "media.bin")
                val url = server.url("/image").toString()
                ResumableFile.download(OkHttpClient(), url, file)
                try { ResumableFile.download(OkHttpClient(), url, file); fail("must reject wrong offset") }
                catch (_: java.io.IOException) { assertEquals("abc", file.readText()) }
            } finally { dir.deleteRecursively() }
        }
    }
}
