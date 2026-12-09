package com.github.keeganwitt.workalcove.services

import android.app.AlarmManager
import android.app.AlarmManager.OnAlarmListener
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import com.github.keeganwitt.workalcove.receivers.WorkAlcoveDeviceAdminReceiver
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility
import java.util.Date

// This service simply registers a screen-off listener that will be called
// when the user locks the screen. When this happens, this service
// will freeze all the apps that the user launched through Unfreeze & Launch
// during the last session.
class FreezeService : Service() {
    // The actual receiver of the screen-off event
    private val mLockReceiver: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                // Save usage statistics right now!
                // We need to use the statics at this moment
                // for "skipping foreground apps"
                // No app is foreground after the screen is locked.
                mScreenLockTime = Date().getTime()
                if (SettingsManager.instance.skipForegroundEnabled &&
                    Utility.checkUsageStatsPermission(this@FreezeService)
                ) {
                    val usm = checkNotNull(getSystemService(UsageStatsManager::class.java))
                    mUsageStats =
                        usm.queryAndAggregateUsageStats(
                            mScreenLockTime - APP_INACTIVE_TIMEOUT,
                            mScreenLockTime,
                        )
                }

                // Delay the work so that it can be canceled if the screen
                // gets unlocked before the delay passes
                mAlarmManager!!.set(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + (
                        SettingsManager.instance
                            .autoFreezeDelay
                            .toLong()
                    ) * 1000,
                    null,
                    mFreezeWork,
                    null,
                )
                registerReceiver(mUnlockReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
            }
        }

    // The receiver of the screen-on event
    // Cancels the freeze job if the designated delay has not passed
    private val mUnlockReceiver: BroadcastReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                mAlarmManager!!.cancel(mFreezeWork)
            }
        }

    // Usage statistics when the screen was locked
    // We keep it here since we need the data AT THE MOMENT when screen gets locked
    // If we don't have the permission to use UsageStats
    // or "do not freeze foreground apps" is not enabled,
    // then we won't need any usage stats, so we just keep
    // it empty in those cases
    private var mUsageStats: MutableMap<String?, UsageStats?> = HashMap<String?, UsageStats?>()
    private var mScreenLockTime: Long = -1

    // Delayed work
    private var mAlarmManager: AlarmManager? = null

    private val mFreezeWork =
        OnAlarmListener {
            synchronized(FreezeService::class.java) {
                // Cancel the unlock receiver first - the delay has passed if this work is executed
                unregisterReceiver(mUnlockReceiver)

                if (sAppToFreeze.size > 0) {
                    val dpm = checkNotNull(getSystemService(DevicePolicyManager::class.java))
                    val adminComponent =
                        ComponentName(this@FreezeService, WorkAlcoveDeviceAdminReceiver::class.java)
                    val frozenNow = ArrayList<String>()
                    for (app in sAppToFreeze) {
                        var shouldFreeze = true
                        val stats = mUsageStats.get(app)
                        if (stats != null && mScreenLockTime - stats.getLastTimeUsed() <= APP_INACTIVE_TIMEOUT &&
                            stats.getTotalTimeInForeground() >= APP_INACTIVE_TIMEOUT
                        ) {
                            // Don't freeze foreground apps if requested
                            shouldFreeze = false
                        }

                        if (shouldFreeze && !app.isNullOrBlank()) {
                            dpm.setApplicationHidden(adminComponent, app, true)
                            frozenNow.add(app)
                        }
                    }
                    Utility.notifyShortcutLabelsChanged(this@FreezeService, frozenNow, frozen = true)
                    sAppToFreeze.clear()
                }
                stopSelf()
            }
        }

    override fun onCreate() {
        super.onCreate()
        mAlarmManager = getSystemService(AlarmManager::class.java)
        // This is the only thing that we do
        registerReceiver(mLockReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        // Use foreground notification to keep this service alive until screen is locked
        setForeground()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(mLockReceiver)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun setForeground() {
        val notification =
            Utility.buildNotification(
                this,
                getString(R.string.service_auto_freeze_title),
                getString(R.string.service_auto_freeze_title),
                getString(R.string.service_auto_freeze_desc),
                R.drawable.ic_lock_open_white_24dp,
            )

        // Add a quick action to freeze all applications in list right now
        // by just reusing the intent for the "freeze all" desktop shortcut
        val intentFreeze: Intent = Intent(DummyActivity.PUBLIC_FREEZE_ALL)
        // The intent for the shortcut lives in the main profile, while this
        // service runs in the work profile.
        Utility.transferIntentToProfileUnsigned(this, intentFreeze)
        notification.actions =
            arrayOf<Notification.Action>(
                Notification.Action
                    .Builder(
                        null,
                        getString(R.string.service_auto_freeze_now),
                        PendingIntent.getActivity(this, 0, intentFreeze, PendingIntent.FLAG_IMMUTABLE),
                    ).build(),
            )

        // Show the notification and begin foreground operation
        startForeground(NOTIFICATION_ID, notification)
    }

    companion object {
        // Use a static variable and static methods to store the current list to be frozen
        // We don't need to run this service in another process, so the static context should
        // be sufficient for this. DummyActivity will use these static methods to add more apps
        // to the list
        private val sAppToFreeze: MutableList<String?> = ArrayList<String?>()

        @Synchronized
        fun registerAppToFreeze(app: String?) {
            if (!sAppToFreeze.contains(app)) {
                sAppToFreeze.add(app)
            }
        }

        @Synchronized
        fun hasPendingAppToFreeze(): Boolean = sAppToFreeze.size > 0

        // An app being inactive for this amount of time will be frozen
        private const val APP_INACTIVE_TIMEOUT: Long = 1000

        // Notification ID
        private const val NOTIFICATION_ID = 0xe49c0
    }
}
