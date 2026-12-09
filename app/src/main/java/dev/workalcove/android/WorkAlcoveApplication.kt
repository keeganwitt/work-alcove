package dev.workalcove.android

import android.app.Application
import android.content.Intent
import android.content.ServiceConnection
import dev.workalcove.android.services.FileShuttleService
import dev.workalcove.android.services.WorkProfileService
import dev.workalcove.android.util.LocalStorageManager
import dev.workalcove.android.util.SettingsManager
import dev.workalcove.android.util.Utility

class WorkAlcoveApplication : Application() {
    private var mWorkProfileServiceConnection: ServiceConnection? = null
    private var mFileShuttleServiceConnection: ServiceConnection? = null

    override fun onCreate() {
        super.onCreate()
        LocalStorageManager.initialize(this)
        SettingsManager.initialize(this)
        if (Utility.isProfileOwner(this)) {
            Utility.hideMainActivityInManagedProfile(this)
        }
    }

    fun bindWorkProfileService(conn: ServiceConnection?, foreground: Boolean) {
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
