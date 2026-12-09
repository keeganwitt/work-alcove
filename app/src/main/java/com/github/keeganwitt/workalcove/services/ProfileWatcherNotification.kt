package com.github.keeganwitt.workalcove.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.receivers.WatcherActionReceiver
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility

object ProfileWatcherNotification {
    private const val CHANNEL_ID = "WorkAlcoveProfileWatcher"
    private const val NOTIFICATION_ID = 0x52b00

    fun sync(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (!SettingsManager.instance.profileWatcherEnabled || !Utility.isWorkProfileAvailable(context)) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        ensureChannel(context, nm)

        val paused = Utility.isWorkProfilePaused(context)
        val toggleSettingsIntent =
            Intent(context, WatcherActionReceiver::class.java).apply {
                action = WatcherActionReceiver.ACTION_OPEN_WORK_SETTINGS
            }
        val togglePending =
            PendingIntent.getBroadcast(
                context,
                1,
                toggleSettingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val freezeAllIntent =
            Intent(DummyActivity.PUBLIC_FREEZE_ALL).apply {
                setClass(context, DummyActivity::class.java)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        val freezePending =
            PendingIntent.getActivity(
                context,
                2,
                freezeAllIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val title =
            if (paused) {
                context.getString(R.string.work_widget_paused)
            } else {
                context.getString(R.string.work_widget_active)
            }
        val toggleLabel =
            if (paused) {
                context.getString(R.string.profile_watcher_resume_action)
            } else {
                context.getString(R.string.profile_watcher_pause_action)
            }

        val notification =
            Notification
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_white_24dp)
                .setContentTitle(title)
                .setContentText(context.getString(R.string.profile_watcher_notification_desc))
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, toggleLabel, togglePending).build())
                .addAction(
                    Notification.Action
                        .Builder(null, context.getString(R.string.freeze_all), freezePending)
                        .build(),
                ).build()

        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel(
        context: Context,
        nm: NotificationManager,
    ) {
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.profile_watcher_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                )
            nm.createNotificationChannel(channel)
        }
    }
}
