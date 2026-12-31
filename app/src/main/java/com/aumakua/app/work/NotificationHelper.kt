package com.aumakua.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aumakua.app.MainActivity
import com.aumakua.app.R

/** Notification channels + helpers (post/story/download/error). */
object NotificationHelper {
    const val CHANNEL_POSTS = "posts"
    const val CHANNEL_STORIES = "stories"
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_ERRORS = "errors"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        fun channel(id: String, nameRes: Int, descRes: Int) {
            val ch = NotificationChannel(
                id,
                context.getString(nameRes),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(descRes) }
            mgr.createNotificationChannel(ch)
        }
        channel(CHANNEL_POSTS, R.string.notif_channel_posts, R.string.notif_channel_posts_desc)
        channel(CHANNEL_STORIES, R.string.notif_channel_stories, R.string.notif_channel_stories_desc)
        channel(CHANNEL_DOWNLOADS, R.string.notif_channel_downloads, R.string.notif_channel_downloads_desc)
        channel(CHANNEL_ERRORS, R.string.notif_channel_errors, R.string.notif_channel_errors_desc)
    }

    private fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openAppIntent(context: Context, route: String = "home", requestCode: Int = route.hashCode()): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("route", route)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun notify(
        context: Context,
        channel: String,
        id: Int,
        title: String,
        text: String,
        route: String = "home",
    ) {
        if (!canPost(context)) return
        ensureChannels(context)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_placeholder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, route, id))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }

    /** Build an ongoing notification for long downloads, showing a percentage only when known. */
    fun progressNotification(
        context: Context,
        id: Int,
        title: String,
        text: String,
        progress: Int?,
    ): android.app.Notification {
        ensureChannels(context)
        val boundedProgress = progress?.coerceIn(0, 100)
        val displayText = boundedProgress?.let {
            context.getString(R.string.downloads_notification_progress, text, it)
        } ?: text
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_placeholder)
            .setContentTitle(title)
            .setContentText(displayText)
            .setProgress(100, boundedProgress ?: 0, boundedProgress == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context, "downloads", id))
            .build()
    }
}
