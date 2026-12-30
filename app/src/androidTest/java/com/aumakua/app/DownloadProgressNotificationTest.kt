package com.aumakua.app

import android.app.Notification
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aumakua.app.work.NotificationHelper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies notification payloads without posting user-visible notifications or requiring permission. */
@RunWith(AndroidJUnit4::class)
class DownloadProgressNotificationTest {
    @Test fun determinateProgressIsClampedLocalisedAndOngoing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notification = NotificationHelper.progressNotification(context, 431_007, "Fixture download", "Running", 37)

        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(37, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(context.getString(com.aumakua.app.R.string.downloads_notification_progress, "Running", 37),
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertNotNull(notification.contentIntent)
        val otherTask = NotificationHelper.progressNotification(context, 431_011, "Other download", "Running", 37)
        assertNotEquals("separate download notifications need separate tap intents",
            notification.contentIntent, otherTask.contentIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            assertEquals(NotificationHelper.CHANNEL_DOWNLOADS, notification.channelId)
    }

    @Test fun determinateValuesAreBoundedAndUnknownWorkUsesIndeterminateBarWithoutPercent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val tooHigh = NotificationHelper.progressNotification(context, 431_008, "Fixture", "Running", 140)
        assertEquals(100, tooHigh.extras.getInt(Notification.EXTRA_PROGRESS))
        val tooLow = NotificationHelper.progressNotification(context, 431_009, "Fixture", "Running", -7)
        assertEquals(0, tooLow.extras.getInt(Notification.EXTRA_PROGRESS))

        val unknown = NotificationHelper.progressNotification(context, 431_010, "Profile scan", "Scanning · 12 posts", null)
        assertEquals(100, unknown.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(0, unknown.extras.getInt(Notification.EXTRA_PROGRESS))
        assertTrue(unknown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals("Scanning · 12 posts", unknown.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }
}
