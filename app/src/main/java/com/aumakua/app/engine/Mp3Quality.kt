package com.aumakua.app.engine

import java.io.File
import kotlin.math.roundToInt
import java.io.RandomAccessFile

/** Inspect MPEG-1 Layer III frames, excluding ID3 artwork/tags and trailing ID3v1. */
object Mp3Quality {
    private val bitrates = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)

    /** Average encoded audio bitrate from frame bytes and sample count; never filesize/track duration. */
    fun averageKbps(file: File): Int? = runCatching {
        RandomAccessFile(file, "r").use { input ->
            var position = audioStart(input)
            var frames = 0
            var frameBytes = 0L
            var sampleRate = 0
            while (position < input.length()) {
                val remaining = input.length() - position
                input.seek(position)
                if (remaining == 128L && input.read() == 84 && input.read() == 65 && input.read() == 71) break
                if (remaining < 4) return@use null
                input.seek(position)
                val a = input.readUnsignedByte(); val b = input.readUnsignedByte()
                val c = input.readUnsignedByte(); input.readUnsignedByte()
                if (a != 255 || b and 0xe0 != 0xe0 || b ushr 3 and 3 != 3 || b ushr 1 and 3 != 1)
                    return@use null // Require MPEG-1 Layer III; don't infer from arbitrary payload bytes.
                val bitrateIndex = c ushr 4 and 15
                val kbps = bitrates[bitrateIndex]
                if (kbps == 0) return@use null
                val rate = when (c ushr 2 and 3) { 0 -> 44100; 1 -> 48000; 2 -> 32000; else -> return@use null }
                if (sampleRate != 0 && sampleRate != rate) return@use null
                sampleRate = rate
                val length = 144000 * kbps / rate + (c ushr 1 and 1)
                if (length > remaining) return@use null
                frameBytes += length
                position += length
                frames++
            }
            if (frames < 3 || sampleRate == 0) null
            else (frameBytes * 8.0 * sampleRate / (frames.toDouble() * 1152.0 * 1000.0)).roundToInt()
        }
    }.getOrNull()

    /** Strict constant 320-kbps verification retained for callers that explicitly need 320. */
    fun is320(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { input ->
            var position = audioStart(input)
            var frames = 0
            while (position < input.length()) {
                val remaining = input.length() - position
                input.seek(position)
                if (remaining == 128L && input.read() == 84 && input.read() == 65 && input.read() == 71) break
                if (remaining < 4) return@use false
                input.seek(position)
                val a = input.readUnsignedByte(); val b = input.readUnsignedByte()
                val c = input.readUnsignedByte(); input.readUnsignedByte()
                if (a != 255 || b and 254 != 250 || c ushr 4 != 14) return@use false
                val sampleRate = when (c ushr 2 and 3) { 0 -> 44100; 1 -> 48000; 2 -> 32000; else -> return@use false }
                val length = 144000 * 320 / sampleRate + (c ushr 1 and 1)
                if (length > remaining) return@use false
                position += length; frames++
            }
            frames >= 3
        }
    }.getOrDefault(false)

    private fun audioStart(input: RandomAccessFile): Long {
        if (input.length() < 10) return 0
        input.seek(0)
        val header = ByteArray(10); input.readFully(header)
        if (header[0] != 73.toByte() || header[1] != 68.toByte() || header[2] != 51.toByte()) return 0
        val sizes = header.sliceArray(6..9).map { it.toInt() and 255 }
        if (sizes.any { it >= 128 }) return input.length()
        val tagSize = sizes.fold(0L) { size, value -> (size shl 7) or value.toLong() }
        return 10 + tagSize + if (header[3].toInt() == 4 && header[5].toInt() and 16 != 0) 10 else 0
    }
}
