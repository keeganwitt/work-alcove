package com.github.keeganwitt.workalcove.receivers

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.services.AppWatcherNotification
import com.github.keeganwitt.workalcove.util.Utility

class WatcherActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_FREEZE_APP -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: return
                val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
                if (!dpm.isProfileOwnerApp(context.packageName)) return
                val admin = ComponentName(context, WorkAlcoveDeviceAdminReceiver::class.java)
                dpm.setApplicationHidden(admin, pkg, true)
                AppWatcherNotification.cancel(context, pkg)
                Utility.notifyShortcutLabelsChanged(context, listOf(pkg), frozen = true)
                Toast.makeText(context, context.getString(R.string.freeze_success, pkg), Toast.LENGTH_SHORT).show()
            }

            ACTION_REVOKE_TEMP_PERMS -> {
                val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: return
                val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
                if (!dpm.isProfileOwnerApp(context.packageName)) return
                val admin = ComponentName(context, WorkAlcoveDeviceAdminReceiver::class.java)
                for (perm in SUPERVISED_PERMISSIONS) {
                    runCatching {
                        dpm.setPermissionGrantState(
                            admin,
                            pkg,
                            perm,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
                        )
                    }
                }
                Toast.makeText(context, R.string.app_watcher_permissions_revoked, Toast.LENGTH_SHORT).show()
            }

            ACTION_OPEN_WORK_SETTINGS -> {
                Utility.openWorkProfileSettings(context)
            }
        }
    }

    companion object {
        const val ACTION_FREEZE_APP = "com.github.keeganwitt.workalcove.watcher.FREEZE_APP"
        const val ACTION_REVOKE_TEMP_PERMS = "com.github.keeganwitt.workalcove.watcher.REVOKE_TEMP_PERMS"
        const val ACTION_OPEN_WORK_SETTINGS = "com.github.keeganwitt.workalcove.watcher.OPEN_WORK_SETTINGS"
        const val EXTRA_PACKAGE_NAME = "package_name"

        val SUPERVISED_PERMISSIONS: List<String> =
            listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            )
    }
}
