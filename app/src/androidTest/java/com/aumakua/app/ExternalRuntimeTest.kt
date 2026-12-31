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
        assertEquals("2026.12.12", ExternalEngine.runtimeVersion(context))
        val streamrip = ExternalEngine.streamripSelfTest(context)
        assertEquals("2.2.0", streamrip.optString("version"))
        assertEquals("soundcloud-original+deezer-metadata-only-search-enrichment", streamrip.optString("mode"))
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
        } finally {
            directory.deleteRecursively()
            val usage = com.aumakua.app.work.StorageMaintenance.usage(context)
            val report = org.json.JSONObject().put("api", android.os.Build.VERSION.SDK_INT)
                .put("abi", android.os.Build.SUPPORTED_ABIS.first())
                .put("runtime_bytes", usage.runtime).put("staging_bytes", usage.transfers)
                .put("cache_bytes", usage.cache).put("records_bytes", usage.records)
            val name = "storage-${android.os.Build.VERSION.SDK_INT}.json"
            val file = File(context.getExternalFilesDir("smoke"), name).apply { parentFile!!.mkdirs(); writeText(report.toString()) }
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("mkdir -p /data/local/tmp/aumakua-smoke").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cp ${file.absolutePath} /data/local/tmp/aumakua-smoke/$name").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
    }
}
