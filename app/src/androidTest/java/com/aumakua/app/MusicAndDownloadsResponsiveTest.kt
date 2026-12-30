package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.db.DownloadTaskEntity
import com.aumakua.app.engine.MusicSearch
import com.aumakua.app.ui.downloads.DownloadsScreen
import com.aumakua.app.ui.music.MusicTrackCard
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicAndDownloadsResponsiveTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun musicCandidateAndOfficialGeniusActionFitNarrowRtlLargeText() {
        val track = MusicSearch.Track(MusicSearch.Service.DEEZER, "123", "A very long song title that wraps safely",
            "An artist name long enough to exercise the card layout", null, "https://www.deezer.com/track/123")
        var geniusCalls = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Box(Modifier.width(280.dp)) {
                        MusicTrackCard(track, previewPlaying = false, previewLoading = false, geniusLoading = false,
                            onPreview = {}, onGenius = { geniusCalls++ })
                    }
                }
            } } }
            val card = compose.onNodeWithTag("music-track-deezer-123").fetchSemanticsNode().boundsInRoot
            val genius = compose.onNodeWithTag("genius-link-123").fetchSemanticsNode().boundsInRoot
            assertTrue("candidate card has no width", card.width > 0)
            assertTrue("Genius action must remain inside the card", genius.left >= card.left - 1 && genius.right <= card.right + 1)
            compose.onNodeWithTag("genius-link-123").assertExists().performClick()
            compose.runOnIdle { assertEquals(1, geniusCalls) }
            compose.onNodeWithTag("music-preview-123").assertExists()
        }
    }

    @Test fun downloadsQueueSummaryReflowsWithoutClippingInRtlAtNarrowWidthAndLargeText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val dao = container.db.downloadDao()
        val fixtureId = kotlinx.coroutines.runBlocking {
            dao.insert(DownloadTaskEntity(title = "Responsive queue fixture", source = "offline",
                kind = "EXTERNAL", state = "RUNNING", progress = 48, totalItems = 2, doneItems = 1,
                errorKey = null, errorDetail = null, outputPath = null, createdAt = System.currentTimeMillis(),
                finishedAt = null, payload = null, mode = "FILES", transferredBytes = 512 * 1024L))
        }
        try {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Box(Modifier.width(280.dp)) { DownloadsScreen(container) }
                }
            } } }
            compose.waitUntil(10_000) {
                runCatching { compose.onNodeWithTag("download-task-$fixtureId").fetchSemanticsNode() }.isSuccess
            }
            compose.onNodeWithTag("download-task-header-$fixtureId").assertExists()
            val taskCard = compose.onNodeWithTag("download-task-$fixtureId").fetchSemanticsNode().boundsInRoot
            val pause = compose.onNodeWithTag("download-action-pause-$fixtureId").fetchSemanticsNode().boundsInRoot
            val cancel = compose.onNodeWithTag("download-action-cancel-$fixtureId").fetchSemanticsNode().boundsInRoot
            assertTrue("pause button should fit inside task card", pause.left >= taskCard.left - 1 && pause.right <= taskCard.right + 1)
            assertTrue("cancel button should fit inside task card", cancel.left >= taskCard.left - 1 && cancel.right <= taskCard.right + 1)
            assertTrue("large-font actions should stack vertically", pause.bottom <= cancel.top + 1)
            val tags = listOf("queue-stat-running", "queue-stat-queued", "queue-stat-paused")
            val bounds = tags.map { compose.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
            bounds.forEach { assertTrue("queue stat must be visible", it.width > 0 && it.height > 0) }
            bounds.zipWithNext().forEach { (a, b) ->
                assertTrue("compact queue stats should stack, not overlap", a.bottom <= b.top + 1)
            }
            val sort = compose.onNodeWithTag("downloads-sort").fetchSemanticsNode().boundsInRoot
            assertTrue("sort action must remain on-screen", sort.width > 0)
        }
        } finally { kotlinx.coroutines.runBlocking { dao.getById(fixtureId)?.let { dao.delete(it) } } }
    }
}
