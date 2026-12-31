package com.aumakua.app

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aumakua.app.ui.login.LoginAccessChoice
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginAccessChoiceTest {
    @get:Rule val compose = createEmptyComposeRule()
    @Test fun accountAccessNeedsItsOwnExplicitChoice() {
        var approved = 0
        var guest = 0
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                MaterialTheme { LoginAccessChoice({ approved++ }, { guest++ }) }
            } }
            compose.runOnIdle { assertEquals(0, approved); assertEquals(0, guest) }
            compose.onNodeWithTag("login-keep-guest").performClick()
            compose.runOnIdle { assertEquals(0, approved); assertEquals(1, guest) }
            compose.onNodeWithTag("login-use-account").performClick()
            compose.runOnIdle { assertEquals(1, approved) }
        }
    }
}
