package com.github.keeganwitt.workalcove.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.receivers.WatcherActionReceiver

object AppWatcherNotification {
    private const val CHANNEL_ID = "WorkAlcoveAppWatcher"

    fun show(
        context: Context,
        packageName: String,
        label: String,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(context, nm)

        val freezeIntent =
            Intent(context, WatcherActionReceiver::class.java).apply {
                action = WatcherActionReceiver.ACTION_FREEZE_APP
                putExtra(WatcherActionReceiver.EXTRA_PACKAGE_NAME, packageName)
            }
        val revokeIntent =
            Intent(context, WatcherActionReceiver::class.java).apply {
                action = WatcherActionReceiver.ACTION_REVOKE_TEMP_PERMS
                putExtra(WatcherActionReceiver.EXTRA_PACKAGE_NAME, packageName)
            }

        val requestBase = packageName.hashCode() and 0x7fff
        val freezePending =
            PendingIntent.getBroadcast(
                context,
                requestBase * 2,
                freezeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val revokePending =
            PendingIntent.getBroadcast(
                context,
                requestBase * 2 + 1,
                revokeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            Notification
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_lock_open_white_24dp)
                .setContentTitle(context.getString(R.string.app_watcher_notification_title, label))
                .setContentText(context.getString(R.string.app_watcher_notification_desc))
                .setOngoing(false)
                .setAutoCancel(true)
                .addAction(
                    Notification.Action
                        .Builder(null, context.getString(R.string.freeze_app), freezePending)
                        .build(),
                ).addAction(
                    Notification.Action
                        .Builder(null, context.getString(R.string.app_watcher_revoke_action), revokePending)
                        .build(),
                ).build()

        nm.notify(notificationIdFor(packageName), notification)
    }

    fun cancel(
        context: Context,
        packageName: String,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(notificationIdFor(packageName))
    }

    private fun ensureChannel(
        context: Context,
        nm: NotificationManager,
    ) {
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.app_watcher_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                )
            nm.createNotificationChannel(channel)
        }
    }

    fun notificationIdFor(packageName: String): Int = 0x51a00 + (packageName.hashCode() and 0x0fff)
}
