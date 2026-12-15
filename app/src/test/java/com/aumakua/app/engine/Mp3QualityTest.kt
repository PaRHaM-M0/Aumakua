package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Mp3QualityTest {
    private fun frame(index: Int): ByteArray {
        val kbps = if (index == 14) 320 else 128
        return ByteArray(144000 * kbps / 44100).apply {
            this[0] = 255.toByte(); this[1] = 251.toByte(); this[2] = (index shl 4).toByte()
        }
    }
    private fun check(vararg frames: ByteArray, artwork: Int = 0): Boolean {
        val file = File.createTempFile("mp3-quality-", ".mp3")
        try {
            file.outputStream().use { out ->
                if (artwork > 0) {
                    out.write(byteArrayOf(73, 68, 51, 3, 0, 0, (artwork ushr 21 and 127).toByte(),
                        (artwork ushr 14 and 127).toByte(), (artwork ushr 7 and 127).toByte(), (artwork and 127).toByte()))
                    out.write(ByteArray(artwork))
                }
                frames.forEach { out.write(it) }
            }
            return Mp3Quality.is320(file)
        } finally { file.delete() }
    }
    @Test fun validatesActual320Frames() { assertTrue(check(frame(14), frame(14), frame(14))) }
    @Test fun largeArtworkCannotMasqueradeAs320Audio() { assertFalse(check(frame(9), frame(9), frame(9), artwork = 100000)) }
    @Test fun mixedBitrateAndTruncatedFramesFailClosed() {
        assertFalse(check(frame(14), frame(9), frame(14)))
        assertFalse(check(frame(14), frame(14), frame(14).copyOf(100)))
    }
}
