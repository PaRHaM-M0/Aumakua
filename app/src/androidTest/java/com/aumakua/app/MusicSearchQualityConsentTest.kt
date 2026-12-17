package com.aumakua.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicSearchQualityConsentTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lowerTierShowsActualBitrateAndOnlyConfirmSelectsIt() {
        var selected: Int? = null
        compose.setContent {
            MaterialTheme {
                SoundCloudLowerTierDialog(kbps = 160, onDismiss = {}, onConfirm = { selected = it })
            }
        }
        compose.onNodeWithTag("soundcloud-lower-tier-dialog").assertExists()
        compose.onNodeWithTag("soundcloud-lower-tier-message").assertTextContains("160")
        compose.onNodeWithTag("soundcloud-lower-tier-confirm").performClick()
        compose.runOnIdle { assertEquals(160, selected) }
    }

    @Test fun dismissingTheLowerTierPromptDoesNotSelectOrDownload() {
        var selected: Int? = null
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                SoundCloudLowerTierDialog(kbps = 128, onDismiss = { dismissed = true }, onConfirm = { selected = it })
            }
        }
        compose.onNodeWithTag("soundcloud-lower-tier-message").assertTextContains("128")
        compose.onNodeWithTag("soundcloud-lower-tier-cancel").assertExists().performClick()
        compose.runOnIdle {
            assertNull(selected)
            assertEquals(true, dismissed)
        }
    }
}
