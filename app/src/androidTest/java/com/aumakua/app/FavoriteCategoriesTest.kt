package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.data.FavoritesRepository
import com.aumakua.app.data.PersonalizationBackup
import com.aumakua.app.ui.components.FavoriteCategoriesDialog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoriteCategoriesTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun categorySelectionIsLocalImmediateAndSurvivesRecreationAndBackup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as AumakuaApp).container
        val repo = container.favorites
        val previous = repo.state.value
        val settings = container.settings.exportPersonalization()
        try {
            repo.restore(FavoritesRepository.Snapshot(emptyList(), emptyList()))
            val profile = FavoritesRepository.Profile("category_fixture", "Category fixture", null)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity -> activity.setContent { MaterialTheme { FavoriteCategoriesDialog(repo, profile, {}) } } }
                compose.onNodeWithTag("category-create").performClick()
                compose.onNodeWithTag("category-name").performTextInput("Cars")
                compose.onNodeWithTag("category-save").performClick()
                compose.runOnIdle {
                    assertEquals("Cars", repo.state.value.categories.single().name)
                    assertEquals(1, repo.profiles.value.single().categories.size)
                }
                compose.onNodeWithText("Cars").performClick()
                compose.runOnIdle { assertTrue(repo.profiles.value.single().categories.isEmpty()) }
                compose.onNodeWithText("Cars").performClick()
                compose.runOnIdle {
                    val recreated = FavoritesRepository(context)
                    assertEquals(repo.state.value, recreated.state.value)
                    val json = PersonalizationBackup.export(container.settings, repo)
                    assertFalse(json.contains("sessionid")); assertFalse(json.contains("public_account_user_id"))
                    val backup = PersonalizationBackup.prepare(json)
                    repo.restore(FavoritesRepository.Snapshot(emptyList(), emptyList()))
                    PersonalizationBackup.restore(backup, container.settings, repo)
                    assertEquals(recreated.state.value, repo.state.value)
                }
            }
        } finally { repo.restore(previous); container.settings.restorePersonalization(settings) }
    }
    @Test fun assignmentWithThousandProfilesDoesNotSerializeTheWholeLibrary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = FavoritesRepository(context)
        val previous = repo.state.value
        try {
            repo.restore(FavoritesRepository.Snapshot((1..1000).map { FavoritesRepository.Profile("perf_fixture_$it", "Fixture", null) },
                listOf(FavoritesRepository.Category("fast", "Fast"))))
            val profile = repo.profiles.value.first()
            val before = context.getSharedPreferences("favorite_profiles", 0).getString("profile:perf_fixture_999", null)
            val times = (1..20).map { index ->
                val start = android.os.SystemClock.elapsedRealtimeNanos()
                repo.setCategory(profile, "fast", index % 2 == 0)
                (android.os.SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
            }.sorted()
            assertEquals(before, context.getSharedPreferences("favorite_profiles", 0).getString("profile:perf_fixture_999", null))
            android.util.Log.i("FavoriteCategoriesTest", "1000-profile assignment medianMs=${times[10]} p95Ms=${times[18]}")
            assertTrue("Local selection must not wait for network/fsync: p95=${times[18]}ms", times[18] < 100.0)
        } finally { repo.restore(previous) }
    }
}
