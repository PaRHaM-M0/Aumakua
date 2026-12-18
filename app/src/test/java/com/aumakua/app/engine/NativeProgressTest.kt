package com.aumakua.app.engine

import org.junit.Assert.*
import org.junit.Test

class NativeProgressTest {
    @Test fun `numeric native progress includes real speed and estimate without persisting output`() {
        val progress = NativeProgress.parse("AUMAKUA|512|1024|256.8|2")!!
        assertEquals(512L, progress.bytes)
        assertEquals(256L, progress.speed)
        assertEquals(2L, progress.eta)
        assertEquals(0.5f, progress.fraction, 0.0001f)
    }
    @Test fun `unknown and invalid native fields are not fabricated`() {
        assertEquals(-1L, NativeProgress.parse("AUMAKUA|512|NA|NA|NA")!!.eta)
        assertNull(NativeProgress.parse("AUMAKUA|NaN|1024|Infinity|1"))
        assertNull(NativeProgress.parse("ERROR https://example.test?token=secret"))
    }
}
