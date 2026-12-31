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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoritesManagementTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun fixture() = FavoritesRepository.Snapshot(
        profiles = listOf(
            FavoritesRepository.Profile("fav_alpha", "Alpha", null, 1, setOf("source", "keep", "target"),
                mapOf("source" to 10, "keep" to 7, "target" to 5)),
            FavoritesRepository.Profile("fav_beta", "Beta", null, 2, setOf("source"), mapOf("source" to 20)),
            FavoritesRepository.Profile("fav_gamma", "Gamma", null, 3),
        ),
        categories = listOf(
            FavoritesRepository.Category("source", "Source"),
            FavoritesRepository.Category("keep", "Keep"),
            FavoritesRepository.Category("target", "Target"),
        ),
    )

    private fun openFavorites(repo: FavoritesRepository) = ActivityScenario.launch(MainActivity::class.java).also { scenario ->
        scenario.onActivity { activity -> activity.setContent { MaterialTheme { FavoritesScreen(
            (activity.application as AumakuaApp).container, {}, {}) } } }
    }

    @Test fun categoryRenameAndDeleteHaveExplicitNoAndYesChoices() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = (context.applicationContext as AumakuaApp).container.favorites
        val previous = repo.state.value
        try {
            repo.restore(fixture())
            openFavorites(repo).use {
                compose.onNodeWithTag("favorites-category-select").performClick()
                compose.onNodeWithTag("favorites-manage-categories").performClick()
                compose.onNodeWithTag("category-rename-source").performClick()
                compose.onNodeWithTag("category-rename-name").performTextReplacement("Vehicles")
                compose.onNodeWithTag("category-rename-save").performClick()
                compose.runOnIdle { assertEquals("Vehicles", repo.state.value.categories.first { it.id == "source" }.name) }
                compose.onNodeWithTag("categories-edit-mode").performClick()

                compose.onNodeWithTag("category-remove-source").performClick()
                compose.onNodeWithTag("category-delete-no").performClick()
                compose.runOnIdle { assertTrue(repo.state.value.categories.any { it.id == "source" }) }
                compose.onNodeWithTag("category-remove-source").performClick()
                compose.onNodeWithTag("category-delete-yes").performClick()
                compose.runOnIdle {
                    assertTrue(repo.state.value.categories.none { it.id == "source" })
                    assertTrue(repo.state.value.profiles.all { "source" !in it.categories && "source" !in it.categoryAddedAt })
                }
            }
        } finally { repo.restore(previous) }
    }

    @Test fun favoritesMenuStartsWithEditThenKeepsSortChoicesAndOpensCategoryManager() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = (context.applicationContext as AumakuaApp).container.favorites
        val previous = repo.state.value
        try {
            repo.restore(fixture())
            openFavorites(repo).use {
                compose.onNodeWithTag("favorites-sort").performClick()
                compose.onNodeWithTag("favorites-sort-edit").assertIsDisplayed()
                compose.onNodeWithTag("favorites-sort-NEWEST").assertIsDisplayed()
                val editBounds = compose.onNodeWithTag("favorites-sort-edit").fetchSemanticsNode().boundsInRoot
                val sortBounds = compose.onNodeWithTag("favorites-sort-NEWEST").fetchSemanticsNode().boundsInRoot
                assertTrue("Edit must appear before the sort choices", editBounds.bottom <= sortBounds.top)

                compose.onNodeWithTag("favorites-sort-edit").performClick()
                compose.onNodeWithTag("favorite-categories-dialog").assertExists()
                compose.onNodeWithTag("categories-edit-mode").assertExists()
                compose.onNodeWithTag("categories-close").performClick()
                compose.onNodeWithTag("favorite-categories-dialog").assertDoesNotExist()

                compose.onNodeWithTag("favorites-sort").performClick()
                compose.onNodeWithTag("favorites-sort-FOLLOWERS").assertIsDisplayed()
            }
        } finally { repo.restore(previous) }
    }

    @Test fun longPressSelectMoveNoThenYesAndDeleteCancelPreserveMemberships() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = (context.applicationContext as AumakuaApp).container.favorites
        val previous = repo.state.value
        try {
            repo.restore(fixture())
            openFavorites(repo).use {
                compose.onNodeWithTag("favorites-category-select").performClick()
                compose.onNodeWithTag("favorites-category-source").performClick()
                compose.onNodeWithTag("favorite-profile-fav_alpha").performTouchInput { longClick() }
                compose.onNodeWithTag("favorite-profile-fav_beta").performClick()
                compose.onNodeWithTag("favorites-selection-bar").assertExists()
                compose.onNodeWithTag("favorites-selection-move").performClick()
                compose.onNodeWithTag("favorites-move-target-target").performClick()
                compose.onNodeWithTag("favorites-move-next").performClick()
                compose.onNodeWithTag("favorites-move-no").performClick()
                compose.runOnIdle { assertEquals(setOf("source", "keep", "target"), repo.state.value.profiles.first().categories) }

                compose.onNodeWithTag("favorites-selection-move").performClick()
                compose.onNodeWithTag("favorites-move-target-target").performClick()
                compose.onNodeWithTag("favorites-move-next").performClick()
                compose.onNodeWithTag("favorites-move-yes").performClick()
                compose.runOnIdle {
                    val alpha = repo.state.value.profiles.first { it.username == "fav_alpha" }
                    val beta = repo.state.value.profiles.first { it.username == "fav_beta" }
                    assertEquals(setOf("keep", "target"), alpha.categories)
                    assertEquals(7L, alpha.categoryAddedAt["keep"])
                    assertEquals(5L, alpha.categoryAddedAt["target"])
                    assertTrue((beta.categoryAddedAt["target"] ?: 0L) > 0L)
                    assertEquals(setOf("target"), beta.categories)
                }

                compose.onNodeWithTag("favorites-category-select").performClick()
                compose.onNodeWithTag("favorites-category-all").performClick()
                compose.onNodeWithTag("favorite-profile-fav_gamma").performTouchInput { longClick() }
                compose.onNodeWithTag("favorites-selection-cancel").performClick()
                compose.onNodeWithTag("favorites-selection-bar").assertDoesNotExist()
                compose.onNodeWithTag("favorite-profile-fav_gamma").performTouchInput { longClick() }
                compose.onNodeWithTag("favorites-selection-delete").performClick()
                compose.onNodeWithTag("favorites-delete-no").performClick()
                compose.runOnIdle { assertTrue(repo.state.value.profiles.any { it.username == "fav_gamma" }) }
                compose.onNodeWithTag("favorites-selection-delete").performClick()
                compose.onNodeWithTag("favorites-delete-yes").performClick()
                compose.runOnIdle { assertTrue(repo.state.value.profiles.none { it.username == "fav_gamma" }) }
            }
        } finally { repo.restore(previous) }
    }

    @Test fun legacyDocumentMigratesOnFirstMutationWithoutLosingCategoryAssignments() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("favorite_profiles", 0)
        val original = preferences.all
        val expected = fixture()
        try {
            check(preferences.edit().clear().putString("document", FavoritesRepository.encode(expected).toString()).commit())
            val migrated = FavoritesRepository(context)
            assertEquals(expected, migrated.state.value)
            migrated.renameCategory("source", "Migrated")
            assertEquals(2, preferences.getInt("schema", 0))
            assertTrue(preferences.getString("document", null) == null)
            assertEquals(setOf("fav_alpha", "fav_beta", "fav_gamma"), preferences.getStringSet("usernames", emptySet()))
            val migratedAlpha = org.json.JSONObject(preferences.getString("profile:fav_alpha", null)!!)
            assertTrue(migratedAlpha.getJSONArray("categories").toString().contains("source"))
            assertEquals("Migrated", migrated.state.value.categories.first { it.id == "source" }.name)
            assertEquals(setOf("source", "keep", "target"), migrated.state.value.profiles.first().categories)
        } finally {
            val editor = preferences.edit().clear()
            original.forEach { (key, value) -> when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            } }
            check(editor.commit())
        }
    }
}
