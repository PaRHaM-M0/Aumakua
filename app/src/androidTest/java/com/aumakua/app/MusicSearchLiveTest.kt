package com.aumakua.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.engine.MusicSearch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Network discovery is not proof of full-track transfer or 320 kbps availability. */
@RunWith(AndroidJUnit4::class)
class MusicSearchLiveTest {
    @Test fun realSearchReturnsSoundCloudAndDeezerTracksWithoutCallingPreviewFullAudio() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveExternal") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val results = MusicSearch.search(context, "Daft Punk")
        for (service in listOf(MusicSearch.Service.SOUNDCLOUD, MusicSearch.Service.DEEZER)) {
            val result = results.single { it.service == service }
            assertNull("Discovery provider unavailable: $service", result.issue)
            assertTrue("Discovery returned no tracks: $service", result.tracks.isNotEmpty())
            assertTrue(result.tracks.size <= 5)
            assertTrue(result.tracks.all { it.title.isNotBlank() && it.url.startsWith("https://") })
        }
        assertEquals("spotify-authorization-required", results.single { it.service == MusicSearch.Service.SPOTIFY }.issue)
    }
}
