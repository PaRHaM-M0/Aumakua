package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.nav.Routes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncodedNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun previewArgumentPreservesPlusPercentAndUnicodeWithoutDoubleDecoding() {
        val url = "https://x.com/example/status/123?text=a+b&encoded=%25&label=سلام&literal=%"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "test-home") {
                    composable("test-home") { LaunchedEffect(Unit) { nav.navigate(Routes.preview(url)) } }
                    composable(Routes.PREVIEW, arguments = listOf(navArgument("url") { type = NavType.StringType })) { entry ->
                        Text(entry.arguments?.getString("url").orEmpty(), Modifier.testTag("decoded-link"))
                    }
                }
            } }
            compose.onNodeWithTag("decoded-link").assertTextEquals(url)
        }
    }
}
