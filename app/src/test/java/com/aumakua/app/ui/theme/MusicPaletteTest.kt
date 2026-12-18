package com.aumakua.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class MusicPaletteTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }
    @Test fun `both appearances have readable neutral content and no purple selected container`() {
        for (dark in listOf(false, true)) {
            val c = musicColors(dark)
            assertTrue(contrast(c.onBackground, c.background) > 7)
            assertTrue(contrast(c.onSurfaceVariant, c.surface) >= 4.5f)
            assertTrue(contrast(c.primary, c.surface) >= 4.5f)
            val selected = c.secondaryContainer
            assertTrue(kotlin.math.abs(selected.red - selected.blue) < 0.04f)
            assertTrue(kotlin.math.abs(selected.green - selected.blue) < 0.04f)
        }
    }
}
