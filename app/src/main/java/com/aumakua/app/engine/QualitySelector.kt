package com.aumakua.app.engine

import com.aumakua.app.core.SettingsRepository

/**
 * Picks a video rendition for the configured quality preference.
 * Honest behaviour: never promises an unavailable quality — when nothing
 * matches the cap, the lowest available rendition is returned with
 * `fallback = true` so the UI can explain what happened.
 */
object QualitySelector {

    data class Selection(val url: String, val fallback: Boolean)

    fun capFor(setting: SettingsRepository.Quality): Int = when (setting) {
        SettingsRepository.Quality.HIGHEST -> Int.MAX_VALUE
        SettingsRepository.Quality.MAX_1080 -> 1080
        SettingsRepository.Quality.MAX_720 -> 720
        SettingsRepository.Quality.MAX_480 -> 480
    }

    fun choose(variants: List<VideoVariant>, setting: SettingsRepository.Quality): Selection? {
        if (variants.isEmpty()) return null
        val cap = capFor(setting)
        if (cap == Int.MAX_VALUE) {
            return Selection(variants.maxBy { score(it) }.url, fallback = false)
        }
        val eligible = variants.filter { dimensionOf(it) in 1..cap }
        return if (eligible.isNotEmpty()) {
            Selection(eligible.maxBy { score(it) }.url, fallback = false)
        } else {
            // Everything is above the cap: take the smallest available and say so.
            Selection(variants.minBy { score(it) }.url, fallback = true)
        }
    }

    /** Quality class uses the short edge, including portrait video. */
    private fun dimensionOf(v: VideoVariant): Int = when {
        v.height > 0 && v.width > 0 -> minOf(v.height, v.width)
        v.height > 0 -> v.height
        v.width > 0 -> v.width
        else -> Int.MAX_VALUE - 1 // unknown size: treat as "largest"
    }

    private fun score(v: VideoVariant): Long =
        dimensionOf(v).toLong() * 1_000_000L + (v.bitrate ?: 0).toLong()
}
