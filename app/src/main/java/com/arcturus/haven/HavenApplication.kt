package com.arcturus.haven

import android.app.Application
import android.content.Intent
import android.content.ServiceConnection
import com.arcturus.haven.launcher.bridge.HavenProfileSession.initialize
import com.arcturus.haven.services.FileShuttleService
import com.arcturus.haven.services.HavenService
import com.arcturus.haven.util.LocalStorageManager
import com.arcturus.haven.util.SettingsManager
import com.arcturus.haven.util.Utility

class HavenApplication : Application() {
    private var mHavenServiceConnection: ServiceConnection? = null
    private var mFileShuttleServiceConnection: ServiceConnection? = null

    override fun onCreate() {
        super.onCreate()
        LocalStorageManager.initialize(this)
        SettingsManager.initialize(this)
        initialize(this)
        if (Utility.isProfileOwner(this)) {
            Utility.hideMainActivityInManagedProfile(this)
        }
    }

    fun bindHavenService(conn: ServiceConnection?, foreground: Boolean) {
        unbindHavenService()
        val intent = Intent(getApplicationContext(), HavenService::class.java)
        intent.putExtra("foreground", foreground)
        bindService(intent, conn!!, BIND_AUTO_CREATE)
        mHavenServiceConnection = conn
    }

    fun bindFileShuttleService(conn: ServiceConnection?) {
        unbindFileShuttleService()

        val intent = Intent(getApplicationContext(), FileShuttleService::class.java)
        bindService(intent, conn!!, BIND_AUTO_CREATE)
        mFileShuttleServiceConnection = conn
    }

    fun unbindHavenService() {
        if (mHavenServiceConnection != null) {
            try {
                unbindService(mHavenServiceConnection!!)
            } catch (e: Exception) {
                // This method call might fail if the service is already unbound
                // just ignore anything that might happen.
                // We will be stopping already if this would ever happen.
            }
        }

        mHavenServiceConnection = null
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
