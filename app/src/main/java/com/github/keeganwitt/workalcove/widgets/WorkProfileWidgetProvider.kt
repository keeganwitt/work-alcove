package com.github.keeganwitt.workalcove.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.widget.RemoteViews
import androidx.core.content.edit
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.ui.MainActivity
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.Utility

/** Home widget showing Work profile state with one-tap access & Freeze All actions. */
class WorkProfileWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { updateWidget(context, manager, it) }
    }

    companion object {
        private const val PREF_WIDGET = "work_profile_widget"
        private const val KEY_ACTIVE_COUNT = "active_count"
        private const val KEY_FROZEN_COUNT = "frozen_count"

        fun updateStats(
            context: Context,
            activeCount: Int,
            frozenCount: Int,
        ) {
            context.getSharedPreferences(PREF_WIDGET, Context.MODE_PRIVATE).edit {
                putInt(KEY_ACTIVE_COUNT, activeCount)
                putInt(KEY_FROZEN_COUNT, frozenCount)
            }
            updateAll(context)
        }

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager
                .getAppWidgetIds(ComponentName(context, WorkProfileWidgetProvider::class.java))
                .forEach { updateWidget(context, manager, it) }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val prefs = context.getSharedPreferences(PREF_WIDGET, Context.MODE_PRIVATE)
            val active = prefs.getInt(KEY_ACTIVE_COUNT, -1)
            val frozen = prefs.getInt(KEY_FROZEN_COUNT, -1)
            val available = runCatching { Utility.isWorkProfileAvailable(context) }.getOrDefault(false)
            val paused = available && isWorkProfilePaused(context)
            val autoFreezeCount =
                LocalStorageManager.instance
                    .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE)
                    .count { it.isNotBlank() }

            val statusText =
                when {
                    !available -> context.getString(R.string.work_widget_setup_required)
                    paused -> context.getString(R.string.work_widget_paused)
                    active >= 0 && frozen >= 0 -> context.getString(R.string.work_widget_app_counts, active, frozen)
                    autoFreezeCount > 0 -> context.getString(R.string.work_widget_auto_freeze_count, autoFreezeCount)
                    else -> context.getString(R.string.work_widget_active)
                }

            val openIntent =
                pendingActivity(
                    context,
                    appWidgetId * 2,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                )
            val freezeIntent =
                pendingActivity(
                    context,
                    appWidgetId * 2 + 1,
                    Intent(DummyActivity.PUBLIC_FREEZE_ALL).apply {
                        component = ComponentName(context, DummyActivity::class.java)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    },
                )

            val views =
                RemoteViews(context.packageName, R.layout.widget_work_profile).apply {
                    setTextViewText(R.id.work_profile_widget_status, statusText)
                    setOnClickPendingIntent(R.id.work_profile_widget_open_btn, openIntent)
                    setOnClickPendingIntent(R.id.work_profile_widget_root, openIntent)
                    setOnClickPendingIntent(R.id.work_profile_widget_freeze_btn, freezeIntent)
                }
            manager.updateAppWidget(appWidgetId, views)
        }

        private fun isWorkProfilePaused(context: Context): Boolean {
            val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
            val users = context.getSystemService(UserManager::class.java) ?: return false
            val currentUser = Process.myUserHandle()
            return runCatching {
                val workUser =
                    launcherApps.profiles.firstOrNull { profile ->
                        profile != currentUser && (
                            Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM ||
                                launcherApps.getLauncherUserInfo(profile)?.userType == UserManager.USER_TYPE_PROFILE_MANAGED
                        )
                    }
                workUser != null && users.isQuietModeEnabled(workUser)
            }.getOrDefault(false)
        }

        private fun pendingActivity(
            context: Context,
            requestCode: Int,
            intent: Intent,
        ): PendingIntent =
            PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
