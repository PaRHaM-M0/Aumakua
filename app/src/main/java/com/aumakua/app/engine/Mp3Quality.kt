package com.aumakua.app.engine

import java.io.File
import java.io.RandomAccessFile

/** Strict MPEG-1 Layer III 320-kbps frame verification, excluding ID3 artwork/tags.
 * Used only after Android has independently recognized a single audio track.
 * Never estimate bitrate from total filesize: large cover art can inflate it.
 */
object Mp3Quality {
    fun is320(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { input ->
            var position = 0L
            if (input.length() >= 10) {
                val header = ByteArray(10); input.readFully(header)
                if (header[0] == 73.toByte() && header[1] == 68.toByte() && header[2] == 51.toByte()) {
                    val sizes = header.sliceArray(6..9).map { it.toInt() and 255 }
                    if (sizes.any { it >= 128 }) return@use false
                    val tagSize = sizes.fold(0L) { size, value -> (size shl 7) or value.toLong() }
                    position = 10 + tagSize + if (header[3].toInt() == 4 && header[5].toInt() and 16 != 0) 10 else 0
                }
            }
            var frames = 0
            while (position < input.length()) {
                val remaining = input.length() - position
                input.seek(position)
                if (remaining == 128L && input.read() == 84 && input.read() == 65 && input.read() == 71) break
                if (remaining < 4) return@use false
                input.seek(position)
                val a = input.readUnsignedByte(); val b = input.readUnsignedByte()
                val c = input.readUnsignedByte(); input.readUnsignedByte()
                // Sync + MPEG-1 + Layer III. Do not trust filenames or the selected format's claim.
                if (a != 255 || b and 254 != 250 || c ushr 4 != 14) return@use false
                val sampleRate = when (c ushr 2 and 3) { 0 -> 44100; 1 -> 48000; 2 -> 32000; else -> return@use false }
                val length = 144000 * 320 / sampleRate + (c ushr 1 and 1)
                if (length > remaining) return@use false
                position += length; frames++
            }
            frames >= 3
        }
    }.getOrDefault(false)
}
