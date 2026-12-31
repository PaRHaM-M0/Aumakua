package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.FavoritesRepository
import com.aumakua.app.ui.browser.FavoritesScreen
import com.aumakua.app.ui.components.SearchTitle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoritesAndCapsuleTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun backupMergeCombinesSameNameCategoriesAndReplaceIsExplicit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val old = container.favorites.state.value
        val settings = container.settings.exportPersonalization()
        try {
            container.favorites.restore(FavoritesRepository.Snapshot(listOf(
                FavoritesRepository.Profile("alpha", "A", null, 1, setOf("local"), mapOf("local" to 2), 100)
            ), listOf(FavoritesRepository.Category("local", "Cars"))))
            container.settings.hiddenProfiles = setOf("alpha")
            val incoming = com.aumakua.app.data.PersonalizationBackup.Prepared(
                org.json.JSONObject(settings.toString()).put("hiddenProfiles", org.json.JSONArray().put("beta")),
                FavoritesRepository.Snapshot(listOf(FavoritesRepository.Profile("beta", "B", null, 3, setOf("remote"), mapOf("remote" to 4), 500)),
                    listOf(FavoritesRepository.Category("remote", "Cars"))))
            com.aumakua.app.data.PersonalizationBackup.restore(incoming, container.settings, container.favorites, merge = true)
            val combined = container.favorites.state.value
            assertEquals(1, combined.categories.size)
            assertEquals(setOf("alpha", "beta"), combined.profiles.map { it.username }.toSet())
            assertTrue(combined.profiles.all { it.categories == setOf("local") })
            assertEquals(setOf("alpha", "beta"), container.settings.hiddenProfiles)
            assertEquals("beta", FavoritesRepository.sorted(combined.profiles, FavoritesRepository.Sort.FOLLOWERS).first().username)
            assertEquals(500L, FavoritesRepository(context).profiles.value.first { it.username == "beta" }.followers)
            com.aumakua.app.data.PersonalizationBackup.restore(incoming, container.settings, container.favorites, merge = false)
            assertEquals(listOf("beta"), container.favorites.profiles.value.map { it.username })
            assertEquals(setOf("beta"), container.settings.hiddenProfiles)
        } finally {
            container.favorites.restore(old); container.settings.restorePersonalization(settings)
        }
    }

    @Test fun archiveStarFiltersToFavoritedProfilesAndMonitorPickerUsesSameFavorites() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val container = (context.applicationContext as AumakuaApp).container
        val favorite = FavoritesRepository.Profile("favorite_integration_fixture", "Favorite", null)
        val other = "nonfavorite_integration_fixture"
        val added = container.favorites.profiles.value.none { it.username == favorite.username }
        val ids = listOf("favorite-integration-1", "favorite-integration-2")
        try {
            if (added) container.favorites.toggle(favorite)
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                listOf(favorite.username, other).forEachIndexed { index, username ->
                    container.db.archiveDao().upsert(com.aumakua.app.data.db.ArchiveEntity(ids[index], null,
                        "https://www.instagram.com/p/fixture$index/", "POST", null, null, System.currentTimeMillis(),
                        username, "https://www.instagram.com/$username/", null, null, null, null, "[]", "[]", 1, null, "[]"))
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.setContent { MaterialTheme { com.aumakua.app.ui.archive.ArchiveScreen(container) } } }
                compose.waitUntil(15000) { compose.onAllNodesWithText("@$other").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("archive-favorites-filter").performClick()
                compose.onNodeWithText("@${favorite.username}").assertExists()
                compose.onNodeWithText("@$other").assertDoesNotExist()
                compose.onNodeWithTag("archive-favorites-filter").performClick()
                compose.onNodeWithText("@$other").assertExists()
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.setContent { MaterialTheme { com.aumakua.app.ui.monitor.MonitorScreen(container, {}, {}, {}) } } }
                compose.onNodeWithContentDescription(context.getString(R.string.monitor_add_page)).performClick()
                compose.onNodeWithTag("monitor-favorites-picker").performClick()
                compose.onNodeWithText("@${favorite.username}").performClick()
                compose.onNodeWithTag("monitor-username-input").assertTextContains(favorite.username)
            }
        } finally {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { container.db.archiveDao().deleteByIds(ids) }
            if (added && container.favorites.profiles.value.any { it.username == favorite.username }) container.favorites.toggle(favorite)
        }
    }

    @Test fun biographyMentionNavigatesInternally() {
        var opened = ""
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { MaterialTheme {
                com.aumakua.app.ui.components.ProfileBiography("@another.page") { opened = it }
            } } }
            compose.onNodeWithText("@another.page").performTouchInput { click(center) }
            compose.runOnIdle { assertEquals("another.page", opened) }
        }
    }

    @Test fun keyboardGoAndDoneSubmitEditedCapsuleWithoutReturningHome() {
        val submitted = mutableListOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                SearchTitle("@first", "@first", { submitted.add(it) })
            } } }
            for (action in listOf(android.view.inputmethod.EditorInfo.IME_ACTION_GO, android.view.inputmethod.EditorInfo.IME_ACTION_DONE)) {
                compose.onNodeWithTag("page-search").performClick().performTextReplacement("@second")
                scenario.onActivity { activity ->
                    val connection = activity.currentFocus?.onCreateInputConnection(android.view.inputmethod.EditorInfo())
                    assertNotNull("Capsule has no active keyboard input connection", connection)
                    connection!!.performEditorAction(action)
                }
            }
            compose.runOnIdle { assertEquals(listOf("@second", "@second"), submitted) }
        }
    }

    @Test fun favoritesSurviveRecreationAndUseThreeColumnClickableCards() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val names = (1..3).map { "favorite_fixture_$it" }
        val added = names.filter { name -> container.favorites.profiles.value.none { it.username == name } }
        var opened = ""
        try {
            added.forEach { container.favorites.toggle(FavoritesRepository.Profile(it, it, null)) }
            val restored = FavoritesRepository(context)
            assertTrue(restored.profiles.value.map { it.username }.containsAll(names))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent { MaterialTheme {
                    FavoritesScreen(container, {}, { opened = it })
                } } }
                val bounds = names.map { compose.onNodeWithTag("favorite-profile-$it").fetchSemanticsNode().boundsInRoot }
                assertEquals(bounds[0].top, bounds[1].top, 1f)
                assertEquals(bounds[1].top, bounds[2].top, 1f)
                assertEquals(bounds[0].width, bounds[2].width, 1f)
                assertTrue(bounds[0].right <= bounds[1].left || bounds[1].right <= bounds[0].left)
                compose.onNodeWithTag("favorite-profile-${names[1]}").performClick()
                compose.runOnIdle { assertEquals(names[1], opened) }
            }
            container.favorites.toggle(FavoritesRepository.Profile(names[0], names[0], null))
            assertFalse(FavoritesRepository(context).profiles.value.any { it.username == names[0] })
        } finally {
            added.forEach { name ->
                if (container.favorites.profiles.value.any { it.username == name })
                    container.favorites.toggle(FavoritesRepository.Profile(name, name, null))
            }
        }
    }
}
