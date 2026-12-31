package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.components.PageReloadEffect
import com.aumakua.app.ui.components.PageReloadHost
import com.aumakua.app.ui.components.SearchTitle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/** Real focus/IME/gestures and loader lifecycle, no social-service success claims. */
@RunWith(AndroidJUnit4::class)
class PageControlsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun capsuleEditsTheQueryAndSubmitsOnlyOnSearch() {
        val submitted = mutableListOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                MaterialTheme { SearchTitle("PINTEREST", "https://pin.it/example", { submitted.add(it) }) }
            } }
            compose.onNodeWithTag("page-search").performClick()
            compose.onNodeWithTag("page-search").assertTextEquals("https://pin.it/example")
            compose.onNodeWithTag("page-search").performTextReplacement("  @corvette  ")
            compose.runOnIdle { assertTrue(submitted.isEmpty()) }
            compose.onNodeWithTag("page-search").performImeAction()
            compose.runOnIdle { assertEquals(listOf("@corvette"), submitted) }
        }
    }

    @Test fun refreshRunsOnceWhileBusyAndRouteChangeRemovesStaleLoader() {
        val calls = AtomicInteger()
        val busy = mutableStateOf(true)
        val route = mutableStateOf(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                MaterialTheme {
                    PageReloadHost(route.value) {
                        if (route.value == 1) PageReloadEffect(busy.value) { calls.incrementAndGet(); busy.value = true }
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("refresh-content"))
                    }
                }
            } }
            compose.onNodeWithTag("page-reload").assertDoesNotExist()
            compose.onNodeWithTag("page-pull-indicator").assertDoesNotExist()
            compose.runOnIdle { assertEquals(0, calls.get()); busy.value = false }
            compose.onNodeWithTag("refresh-content").performTouchInput { swipeDown() }
            compose.waitUntil(5000) { calls.get() == 1 }
            compose.onNodeWithTag("refresh-content").performTouchInput { swipeDown() }
            compose.runOnIdle { assertEquals(1, calls.get()) }
            compose.runOnIdle { route.value = 2 }
            compose.onNodeWithTag("page-reload").assertDoesNotExist()
        }
    }
    @Test fun completedRefreshRetractsWithoutAnotherGestureAndCanRunAgain() = refreshRetracts(asynchronous = true)

    @Test fun synchronousRefreshRetractsWithoutBusyTransition() = refreshRetracts(asynchronous = false)

    private fun refreshRetracts(asynchronous: Boolean) {
        val calls = AtomicInteger()
        val busy = mutableStateOf(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                MaterialTheme {
                    PageReloadHost("refresh") {
                        PageReloadEffect(busy.value) { calls.incrementAndGet(); busy.value = asynchronous }
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("refresh-content"))
                    }
                }
            } }
            repeat(2) { index ->
                compose.onNodeWithTag("refresh-content").performTouchInput { swipeDown() }
                compose.waitUntil(5000) { calls.get() == index + 1 }
                if (asynchronous) {
                    compose.onNodeWithTag("page-pull-indicator").assertIsDisplayed()
                    // Both success and failure complete the loader by clearing busy.
                    compose.runOnIdle { busy.value = false }
                }
                // Crucially no upward swipe/touch is sent after completion.
                compose.waitUntil(5000) {
                    compose.onAllNodesWithTag("page-pull-indicator").fetchSemanticsNodes().isEmpty()
                }
            }
            compose.runOnIdle { assertEquals(2, calls.get()) }
        }
    }

    @Test fun absentLoaderAndRouteChangeNeverLeaveAnIndicatorBehind() {
        val busy = mutableStateOf(false)
        val route = mutableStateOf(1)
        val calls = AtomicInteger()
        val compositions = AtomicInteger()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                MaterialTheme {
                    PageReloadHost(route.value) {
                        remember { compositions.incrementAndGet() }
                        if (route.value == 1) PageReloadEffect(busy.value) { calls.incrementAndGet(); busy.value = true }
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("refresh-content"))
                    }
                }
            } }
            compose.onNodeWithTag("refresh-content").performTouchInput { swipeDown() }
            compose.waitUntil(5000) { calls.get() == 1 }
            compose.onNodeWithTag("page-pull-indicator").assertIsDisplayed()
            compose.runOnIdle { route.value = 2 }
            compose.waitUntil(5000) { compose.onAllNodesWithTag("page-pull-indicator").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("refresh-content").performTouchInput { swipeDown() }
            compose.waitUntil(5000) { compose.onAllNodesWithTag("page-pull-indicator").fetchSemanticsNodes().isEmpty() }
            compose.runOnIdle {
                assertEquals("Disposed loader must not run", 1, calls.get())
                assertEquals("Resetting the indicator must not recreate page content", 1, compositions.get())
            }
        }
    }

}
