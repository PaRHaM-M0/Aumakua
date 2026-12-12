package com.aumakua.app

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.engine.ExternalEngine
import com.aumakua.app.work.ExternalTransfer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real packaged native runtime and muxing, strictly offline. Not live service validation. */
@RunWith(AndroidJUnit4::class)
class ExternalRuntimeTest {
    @Test fun pinnedEngineQuickJsAndSeparateAvMuxRunOnAndroid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("2026.12.06", ExternalEngine.runtimeVersion(context))
        val directory = File(context.cacheDir, "offline-native-smoke")
        try {
            val merged = ExternalEngine.offlinePipelineSmoke(context, directory)
            assertTrue(merged.length() > 0)
            ExternalTransfer.validateTracks(merged, requireAudio = true)
            val extractor = android.media.MediaExtractor()
            try {
                extractor.setDataSource(merged.absolutePath)
                val firstTimes = mutableListOf<Long>()
                for (i in 0 until extractor.trackCount) {
                    extractor.selectTrack(i)
                    firstTimes.add(extractor.sampleTime)
                    extractor.unselectTrack(i)
                    extractor.seekTo(0, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }
                assertTrue("Generated tracks must start in sync", firstTimes.maxOrNull()!! - firstTimes.minOrNull()!! < 100_000)
            } finally { extractor.release() }
        } finally { directory.deleteRecursively() }
    }
}
