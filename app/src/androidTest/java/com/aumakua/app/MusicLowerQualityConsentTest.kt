package com.aumakua.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertExists
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.ui.music.MusicLowerQualityDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicLowerQualityConsentTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lowerTierIsShownWithExactBitrateAndOnlyConfirmSelectsIt() {
        var confirmedBitrate = 0
        var dismissed = 0
        compose.setContent {
            MaterialTheme {
                MusicLowerQualityDialog(
                    kbps = 160,
                    onConfirm = { confirmedBitrate = 160 },
                    onDismiss = { dismissed++ },
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.music_lower_quality_message, 160)).assertExists()
        compose.onNodeWithText(context.getString(R.string.music_lower_quality_download, 160)).performClick()
        compose.runOnIdle {
            assertEquals(160, confirmedBitrate)
            assertEquals(0, dismissed)
        }
    }

    @Test fun cancelDismissesLowerTierPromptWithoutConfirmingDownload() {
        var confirmed = false
        var dismissed = 0
        compose.setContent {
            MaterialTheme {
                MusicLowerQualityDialog(
                    kbps = 160,
                    onConfirm = { confirmed = true },
                    onDismiss = { dismissed++ },
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
        compose.runOnIdle {
            assertEquals(false, confirmed)
            assertEquals(1, dismissed)
        }
    }
}
