package com.aumakua.app.engine

/** Strict numeric-only progress protocol. Never persist native output (may contain URLs). */
data class NativeProgress(val bytes: Long, val total: Long, val speed: Long, val eta: Long) {
    val fraction: Float get() = if (total > 0) (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
    companion object {
        const val TEMPLATE = "download:AUMAKUA|%(progress.downloaded_bytes)s|%(progress.total_bytes,progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s"
        fun parse(line: String): NativeProgress? {
            if (!line.startsWith("AUMAKUA|")) return null
            val values = line.split('|')
            if (values.size != 5) return null
            fun number(index: Int, missing: Long): Long = values[index].toDoubleOrNull()
                ?.takeIf { it.isFinite() && it >= 0 && it < Long.MAX_VALUE.toDouble() }?.toLong() ?: missing
            val bytes = number(1, -1)
            if (bytes < 0) return null
            return NativeProgress(bytes, number(2, -1), number(3, 0), number(4, -1))
        }
    }
}
