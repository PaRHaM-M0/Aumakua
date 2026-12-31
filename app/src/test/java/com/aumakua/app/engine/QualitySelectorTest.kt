package com.aumakua.app.engine

import com.aumakua.app.core.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualitySelectorTest {

    private fun video(url: String, width: Int, height: Int, bitrate: Int = 0) =
        VideoVariant(url = url, width = width, height = height, bitrate = bitrate)

    private val ladder = listOf(
        video("u360", 640, 360, 500),
        video("u720", 1280, 720, 2000),
        video("u1080", 1920, 1080, 4000),
    )

    @Test
    fun `highest picks best score`() {
        val s = QualitySelector.choose(ladder, SettingsRepository.Quality.HIGHEST)!!
        assertEquals("u1080", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `1080 cap selects exactly 1080`() {
        val variants = ladder + video("u2160", 3840, 2160, 9000)
        val s = QualitySelector.choose(variants, SettingsRepository.Quality.MAX_1080)!!
        assertEquals("u1080", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `720 cap selects 720 not 1080`() {
        val s = QualitySelector.choose(ladder, SettingsRepository.Quality.MAX_720)!!
        assertEquals("u720", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `480 cap skips taller variants`() {
        val s = QualitySelector.choose(ladder, SettingsRepository.Quality.MAX_480)!!
        assertEquals("u360", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `fallback to smallest when nothing fits`() {
        // Only 720/1080 available but user asked ≤480 → smallest + fallback flag.
        val variants = listOf(video("u720", 1280, 720), video("u1080", 1920, 1080))
        val s = QualitySelector.choose(variants, SettingsRepository.Quality.MAX_480)!!
        assertEquals("u720", s.url)
        assertTrue(s.fallback)
    }

    @Test
    fun `unknown dimensions treated as largest`() {
        val variants = listOf(video("unk", 0, 0), video("u360", 640, 360))
        val s = QualitySelector.choose(variants, SettingsRepository.Quality.MAX_720)!!
        assertEquals("u360", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `width used when height missing`() {
        val variants = listOf(video("w720", 720, 0), video("w1080", 1080, 0))
        val s = QualitySelector.choose(variants, SettingsRepository.Quality.MAX_720)!!
        assertEquals("w720", s.url)
        assertFalse(s.fallback)
    }

    @Test
    fun `empty variants returns null`() {
        assertNull(QualitySelector.choose(emptyList(), SettingsRepository.Quality.HIGHEST))
    }

    @Test
    fun `capFor maps settings`() {
        assertEquals(Int.MAX_VALUE, QualitySelector.capFor(SettingsRepository.Quality.HIGHEST))
        assertEquals(1080, QualitySelector.capFor(SettingsRepository.Quality.MAX_1080))
        assertEquals(720, QualitySelector.capFor(SettingsRepository.Quality.MAX_720))
        assertEquals(480, QualitySelector.capFor(SettingsRepository.Quality.MAX_480))
    }
    @Test fun `portrait uses short edge and highest has no artificial 8k ceiling`() {
        val variants = listOf(video("portrait720", 720, 1280), video("portrait1080", 1080, 1920),
            video("8k", 7680, 4320), video("beyond8k", 15360, 8640))
        assertEquals("portrait720", QualitySelector.choose(variants, SettingsRepository.Quality.MAX_720)!!.url)
        assertEquals("beyond8k", QualitySelector.choose(variants, SettingsRepository.Quality.HIGHEST)!!.url)
    }
}
