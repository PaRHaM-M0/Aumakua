package com.aumakua.app.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class CapsuleBorderTest {
    @Test fun meteorHeadRemainsInsideSortedActualBorder() {
        for (start in listOf(0f, .2f, .9f)) {
            val stops = capsuleMeteorStops(start, .24f, Color.Gray, Color.Red)
            assertTrue(stops.zipWithNext().all { (a, b) -> a.first <= b.first })
            assertTrue(stops.all { it.first in 0f..1f })
            assertTrue(stops.any { it.second != Color.Gray && it.second != Color.Red })
        }
        assertEquals(capsuleProgressStops(0f, 1f, Color.Gray, Color.Red), capsuleMeteorStops(0f, 1f, Color.Gray, Color.Red))
    }
    @Test fun emptyAndCompleteHaveUniformActualBorder() {
        assertEquals(listOf(0f to Color.Gray, 1f to Color.Gray), capsuleProgressStops(0f, 0f, Color.Gray, Color.Red))
        assertEquals(listOf(0f to Color.Red, 1f to Color.Red), capsuleProgressStops(0f, 1f, Color.Gray, Color.Red))
    }
    @Test fun movingArcWrapsAndKeepsSortedGradientStops() {
        val stops = capsuleProgressStops(.9f, .24f, Color.Gray, Color.Red)
        assertEquals(Color.Red, stops.first().second)
        assertEquals(Color.Red, stops.last().second)
        assertTrue(stops.zipWithNext().all { (a, b) -> a.first <= b.first })
        assertTrue(stops.all { it.first in 0f..1f })
    }
    @Test fun fadedCompletionRestoresNormalBorder() {
        assertEquals(listOf(0f to Color.Gray, 1f to Color.Gray), capsuleProgressStops(0f, 1f, Color.Gray, Color.Transparent))
    }
}
