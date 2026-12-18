package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DownloadPayloadsTest {
    @Test fun `payload larger than Room cursor and WorkManager limits round trips`() {
        val dir = Files.createTempDirectory("aumakua-payload").toFile()
        try {
            val json = "[\"" + "کپشن".repeat(600000) + "\"]"
            val ref = DownloadPayloads.save(dir, json)
            assertTrue(ref.length < 100)
            assertEquals(json, DownloadPayloads.read(dir, ref))
            assertEquals("[]", DownloadPayloads.read(dir, "[]"))
        } finally { dir.deleteRecursively() }
    }
    @Test(expected = IllegalArgumentException::class)
    fun `payload references cannot escape private directory`() {
        DownloadPayloads.read(java.io.File("."), "aumakua-payload-v1:../../secret")
    }
}
