package com.github.keeganwitt.workalcove

import android.app.Application
import android.content.Intent
import android.content.ServiceConnection
import com.github.keeganwitt.workalcove.services.FileShuttleService
import com.github.keeganwitt.workalcove.services.WorkProfileService
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility

class WorkAlcoveApplication : Application() {
    private var mWorkProfileServiceConnection: ServiceConnection? = null
    private var mFileShuttleServiceConnection: ServiceConnection? = null

    override fun onCreate() {
        super.onCreate()
        LocalStorageManager.initialize(this)
        SettingsManager.initialize(this)
        SettingsManager.instance.applyThemeMode()
        if (Utility.isProfileOwner(this)) {
            Utility.hideMainActivityInManagedProfile(this)
        }
    }

    fun bindWorkProfileService(
        conn: ServiceConnection?,
        foreground: Boolean,
    ) {
        unbindWorkProfileService()
        val intent = Intent(getApplicationContext(), WorkProfileService::class.java)
        intent.putExtra("foreground", foreground)
        bindService(intent, conn!!, BIND_AUTO_CREATE)
        mWorkProfileServiceConnection = conn
    }

    fun bindFileShuttleService(conn: ServiceConnection?) {
        unbindFileShuttleService()

        val intent = Intent(getApplicationContext(), FileShuttleService::class.java)
        bindService(intent, conn!!, BIND_AUTO_CREATE)
        mFileShuttleServiceConnection = conn
    }

    fun unbindWorkProfileService() {
        if (mWorkProfileServiceConnection != null) {
            try {
                unbindService(mWorkProfileServiceConnection!!)
            } catch (e: Exception) {
                // This method call might fail if the service is already unbound
                // just ignore anything that might happen.
                // We will be stopping already if this would ever happen.
            }
        }

        mWorkProfileServiceConnection = null
    }

    fun unbindFileShuttleService() {
        if (mFileShuttleServiceConnection != null) {
            try {
                unbindService(mFileShuttleServiceConnection!!)
            } catch (e: Exception) {
                // ...
            }
        }

        mFileShuttleServiceConnection = null
    }
}
