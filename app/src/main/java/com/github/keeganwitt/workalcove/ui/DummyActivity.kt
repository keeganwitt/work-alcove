package com.github.keeganwitt.workalcove.ui

import android.Manifest
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.ServiceConnection
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.StrictMode
import android.os.StrictMode.VmPolicy
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.github.keeganwitt.workalcove.receivers.WorkAlcoveDeviceAdminReceiver
import com.github.keeganwitt.workalcove.BuildConfig
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.WorkAlcoveApplication
import com.github.keeganwitt.workalcove.services.AppWatcherNotification
import com.github.keeganwitt.workalcove.services.FreezeService
import com.github.keeganwitt.workalcove.services.IAppInstallCallback
import com.github.keeganwitt.workalcove.services.IFileShuttleService
import com.github.keeganwitt.workalcove.services.IFileShuttleServiceCallback
import com.github.keeganwitt.workalcove.util.AuthenticationUtility
import com.github.keeganwitt.workalcove.util.FileProviderProxy
import com.github.keeganwitt.workalcove.util.InstallationProgressListener
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility
import java.io.File
import java.io.IOException
import java.util.Arrays
import java.util.Date
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.Volatile

// DummyActivity does nothing about presenting any UI
// It is a wrapper over various different operations
// that might be required to perform across user profiles
// which is only possible through Intents that are in
// the crossProfileIntentFilter
class DummyActivity : AppCompatActivity() {
    private val mLegacyStoragePermissionLauncher =
        registerForActivityResult(RequestPermission()) { granted ->
            if (granted) doStartFileShuttle() else finish()
        }
    private val mNotificationPermissionLauncher = registerForActivityResult(RequestPermission()) { actionStartService() }

    private var mIsProfileOwner = false
    private var mPolicyManager: DevicePolicyManager? = null
    private var mPendingInstallCallback: IAppInstallCallback? = null
    private var mInstallCallbackDispatched = false
    private var mPackageInstallerReceiver: BroadcastReceiver? = null
    private var startingWorkService = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mPolicyManager = getSystemService<DevicePolicyManager?>(DevicePolicyManager::class.java)
        mIsProfileOwner = mPolicyManager!!.isProfileOwnerApp(getPackageName())
        if (mIsProfileOwner) {
            // If we are the profile owner, we enforce all our policies
            // so that we can make sure those are updated with our app
            Utility.enforceWorkProfilePolicies(this)
            Utility.enforceUserRestrictions(this)
            SettingsManager.instance.applyAll()
            if (FINALIZE_PROVISION != getIntent().getAction() && !sHasSuppressedWorkLauncherComponents) {
                sHasSuppressedWorkLauncherComponents = true
                Utility.hideMainActivityInManagedProfile(getApplicationContext())
            }
        }

        init()
    }

    private fun init() {
        val intent = getIntent()

        // First check if we have a registered request from the same process
        // if it passes, we don't have to check if it has proper signature any more
        if (!checkSameProcessRequest(getIntent())) {
            // Check the intent signature first
            // Call checkIntent() first, because we might receive an auth_key from the other side any time.
            // Calling checkIntent() will ensure that the first auth_key is properly received.
            // ONLY the first received one should be stored and trusted.
            if (!AuthenticationUtility.checkIntent(intent)) {
                // If check failed and not in allowed-without-signature list
                if (!ACTIONS_ALLOWED_WITHOUT_SIGNATURE.contains(intent.getAction())) {
                    // Unauthenticated! Just exit IMMEDIATELY
                    finish()
                    return
                }
            }
        }

        if (START_SERVICE == intent.getAction()) {
            startingWorkService = true
            if (mIsProfileOwner && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !sHasRequestedPermission && ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                sHasRequestedPermission = true
                mNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                actionStartService()
            }
        } else if (TRY_START_SERVICE == intent.getAction()) {
            setResult(RESULT_OK)
            finish()
        } else if (INSTALL_PACKAGE == intent.getAction()) {
            captureInstallCallback(intent)
            actionInstallPackage()
        } else if (UNINSTALL_PACKAGE == intent.getAction()) {
            captureInstallCallback(intent)
            actionUninstallPackage()
        } else if (FINALIZE_PROVISION == intent.getAction()) {
            actionFinalizeProvision()
        } else if (UNFREEZE_AND_LAUNCH == intent.getAction() || PUBLIC_UNFREEZE_AND_LAUNCH == intent.getAction()) {
            actionUnfreezeAndLaunch()
        } else if (PUBLIC_FREEZE_ALL == intent.getAction()) {
            actionPublicFreezeAll()
        } else if (FREEZE_ALL_IN_LIST == intent.getAction()) {
            actionFreezeAllInList()
        } else if (START_FILE_SHUTTLE == intent.getAction() || START_FILE_SHUTTLE_2 == intent.getAction()) {
            actionStartFileShuttle()
        } else if (SYNCHRONIZE_PREFERENCE == intent.getAction()) {
            actionSynchronizePreference()
        } else if (FREEZE_PACKAGES == intent.getAction()) {
            actionSetPackagesHidden(true)
        } else if (UNFREEZE_PACKAGES == intent.getAction()) {
            actionSetPackagesHidden(false)
        } else if (SUSPEND_PACKAGES == intent.getAction()) {
            actionSetPackagesSuspended(true)
        } else if (UNSUSPEND_PACKAGES == intent.getAction()) {
            actionSetPackagesSuspended(false)
        } else if (SYNC_SHORTCUT_LABELS == intent.getAction()) {
            actionSyncShortcutLabels()
        } else {
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        if (startingWorkService && START_SERVICE == intent.action) return

        if (PACKAGEINSTALLER_CALLBACK == intent.getAction()) {
            handlePackageInstallerCallback(intent)
            return
        }

        cancelPendingInstallOperation()
        setIntent(intent)
        init()
    }

    override fun onDestroy() {
        cancelPendingInstallOperation()
        super.onDestroy()
    }

    private fun captureInstallCallback(intent: Intent?) {
        mInstallCallbackDispatched = false
        mPendingInstallCallback = null
        if (intent == null || !intent.hasExtra("callback")) {
            return
        }
        val callbackExtra = intent.getBundleExtra("callback")
        if (callbackExtra != null) {
            mPendingInstallCallback =
                IAppInstallCallback.Stub
                    .asInterface(callbackExtra.getBinder("callback"))
        }
    }

    private fun handlePackageInstallerCallback(intent: Intent) {
        val status =
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val pendingUserAction: Intent? = getParcelableIntentExtra(intent, Intent.EXTRA_INTENT)
            if (pendingUserAction != null) {
                try {
                    startActivity(pendingUserAction)
                } catch (e: RuntimeException) {
                    appInstallFinished(RESULT_CANCELED)
                }
            } else {
                appInstallFinished(RESULT_CANCELED)
            }
            return
        }
        appInstallFinished(mapPackageInstallerStatusToResult(status))
    }

    private fun createPackageInstallerCallbackIntentSender(): IntentSender {
        unregisterPackageInstallerReceiver()
        val callbackAction = PACKAGEINSTALLER_CALLBACK + "." + UUID.randomUUID()
        mPackageInstallerReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent,
                ) {
                    handlePackageInstallerCallback(intent)
                }
            }
        ContextCompat.registerReceiver(
            this,
            mPackageInstallerReceiver,
            IntentFilter(callbackAction),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val callbackIntent = Intent(callbackAction)
        callbackIntent.setPackage(getPackageName())
        return PendingIntent
            .getBroadcast(
                this,
                sPendingIntentRequestCode.getAndIncrement(),
                callbackIntent,
                buildPendingIntentFlags(Build.VERSION.SDK_INT),
            ).getIntentSender()
    }

    private fun unregisterPackageInstallerReceiver() {
        if (mPackageInstallerReceiver != null) {
            try {
                unregisterReceiver(mPackageInstallerReceiver)
            } catch (ignored: IllegalArgumentException) {
                // Receiver was already unregistered.
            }
            mPackageInstallerReceiver = null
        }
    }

    private fun cancelPendingInstallOperation() {
        unregisterPackageInstallerReceiver()
        FileProviderProxy.clearForwardProxy()
        dispatchInstallCallback(RESULT_CANCELED)
    }

    private fun dispatchInstallCallback(resultCode: Int) {
        if (mInstallCallbackDispatched) {
            return
        }
        mInstallCallbackDispatched = true
        val callback = mPendingInstallCallback
        mPendingInstallCallback = null
        if (callback == null) {
            return
        }
        try {
            callback.callback(resultCode)
        } catch (ignored: RemoteException) {
            // Caller disconnected; nothing more to report.
        }
    }

    private fun actionFinalizeProvision() {
        if (mIsProfileOwner) {
            finish()
            // Changing a component state can kill the process that is completing
            // managed-profile provisioning. Hide the launcher entry only after the
            // provisioning activity has returned control to Android.
            val appContext = getApplicationContext()
            Handler(Looper.getMainLooper()).postDelayed(
                Runnable { Utility.hideMainActivityInManagedProfile(appContext) },
                5000,
            )
        } else {
            // Set the flag telling MainActivity that we have now finished provisioning
            LocalStorageManager.instance
                .setBoolean(LocalStorageManager.PREF_HAS_SETUP, true)
            LocalStorageManager.instance
                .setBoolean(LocalStorageManager.PREF_IS_SETTING_UP, false)
            val intent: Intent = Intent(SetupWizardActivity.ACTION_PROFILE_PROVISIONED)
            intent.setComponent(ComponentName(this, SetupWizardActivity::class.java))
            startActivity(intent)
            Toast.makeText(this, getString(R.string.provision_finished), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun actionStartService() {
        // This needs to be foreground because this activity won't be able to hold
        // the ServiceConnection to it.
        (getApplication() as WorkAlcoveApplication).bindWorkProfileService(
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    val data = Intent()
                    val bundle = Bundle()
                    bundle.putBinder("service", service)
                    data.putExtra("extra", bundle)
                    setResult(RESULT_OK, data)
                    finish()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    // dummy
                }
            },
            true,
        )
    }

    private fun actionInstallPackage() {
        var uri: Uri? = null
        if (getIntent().hasExtra("package")) {
            uri = Uri.fromParts("package", getIntent().getStringExtra("package"), null)
        }
        val policy = StrictMode.getVmPolicy()
        if (getIntent().hasExtra("apk")) {
            uri = Uri.fromFile(File(checkNotNull(intent.getStringExtra("apk"))))
        } else if (getIntent().hasExtra("direct_install_apk")) {
            // Directly install an APK inside the profile
            // The APK will be an Uri from our own FileProviderProxy
            // which points to an opened Fd in another profile.
            // We must close the Fd when we finish.
            uri = getParcelableUriExtra(getIntent(), "direct_install_apk")
        }

        // A permissive VmPolicy must be set to work around
        // the limitation on cross-application Uri
        StrictMode.setVmPolicy(VmPolicy.Builder().build())

        try {
            actionInstallPackageQ(uri, getIntent().getStringArrayExtra("split_apks"))
        } catch (e: IOException) {
            throw RuntimeException(e)
        } finally {
            // Restore the VmPolicy anyway
            StrictMode.setVmPolicy(policy)
        }
    }

    // On Android Q, ACTION_INSTALL_PACKAGE has been deprecated.
    // We have to switch to using PackageInstaller for the job, which isn't quite
    // as elegant because now we really need to read the entire apk and write to it
    // Keep this case only for Q for now.
    @Throws(IOException::class)
    private fun actionInstallPackageQ(
        uri: Uri?,
        split_apks: Array<String>?,
    ) {
        val pi = getPackageManager().getPackageInstaller()
        val params =
            SessionParams(
                SessionParams.MODE_FULL_INSTALL,
            )
        val sessionId = pi.createSession(params)

        // Show the progress dialog first
        pi.registerSessionCallback(InstallationProgressListener(this, pi, sessionId))

        val session = pi.openSession(sessionId)
        doInstallPackageQ(
            uri,
            split_apks,
            session,
            Runnable {
                if (isFinishing() || isDestroyed()) {
                    session.abandon()
                    return@Runnable
                }
                // We have finished piping the streams, show the progress as 10%
                session.setStagingProgress(0.1f)

                // Commit the session via a not-exported dynamic BroadcastReceiver so Android 14+ BAL
                // restrictions do not block the PackageInstaller callback.
                try {
                    session.commit(createPackageInstallerCallbackIntentSender())
                } catch (e: RuntimeException) {
                    appInstallFinished(RESULT_CANCELED)
                }
            },
        )
    }

    // The background part of the installation process on Q (reading APKs etc)
    // that must be executed on another thread
    // Put them in background to avoid stalling the UI thread
    private fun doInstallPackageQ(
        baseUri: Uri?,
        split_apks: Array<String>?,
        session: PackageInstaller.Session,
        callback: Runnable?,
    ) {
        val uris = ArrayList<Uri>()
        uris.add(baseUri!!)
        if (split_apks != null && split_apks.size > 0) {
            for (apk in split_apks) {
                uris.add(Uri.fromFile(File(apk)))
            }
        }

        Thread(
            Runnable {
                for (uri in uris) {
                    try {
                        getContentResolver().openInputStream(uri).use { `is` ->
                            session
                                .openWrite(
                                    UUID.randomUUID().toString(),
                                    0,
                                    `is`!!.available().toLong(),
                                ).use { os ->
                                    Utility.pipe(`is`, os)
                                    session.fsync(os)
                                }
                        }
                    } catch (e: IOException) {
                    }
                }
                runOnUiThread(callback)
            },
        ).start()
    }

    private fun actionUninstallPackage() {
        actionUninstallPackageQ()
    }

    private fun actionUninstallPackageQ() {
        val pkg = getIntent().getStringExtra("package")
        if (pkg == null || pkg.isEmpty()) {
            appInstallFinished(RESULT_CANCELED)
            return
        }
        val pi = getPackageManager().getPackageInstaller()
        try {
            pi.uninstall(pkg, createPackageInstallerCallbackIntentSender())
        } catch (e: SecurityException) {
            appInstallFinished(RESULT_CANCELED)
        } catch (e: IllegalArgumentException) {
            appInstallFinished(RESULT_CANCELED)
        }
    }

    private fun appInstallFinished(resultCode: Int) {
        // Clear the fd anyway since we have finished installation.
        // Because we might have been installing an APK opened from
        // the other profile. We don't know, but just clean it.
        unregisterPackageInstallerReceiver()
        FileProviderProxy.clearForwardProxy()
        dispatchInstallCallback(resultCode)

        if (!isFinishing()) {
            finish()
        }
    }

    private fun actionUnfreezeAndLaunch() {
        // Unfreeze and launch an app
        // (actually this also works if the app is not frozen at all)
        // For now we only support apps in Work profile,
        // so we just check if we are profile owner here
        if (!mIsProfileOwner) {
            // Forward it to work profile
            val intent: Intent = Intent(UNFREEZE_AND_LAUNCH)
            Utility.transferIntentToProfile(this, intent)
            val packageName = getIntent().getStringExtra("packageName")
            intent.putExtra("packageName", packageName)
            intent.putExtra(
                "shouldFreeze",
                SettingsManager.instance.autoFreezeServiceEnabled &&
                    LocalStorageManager.instance
                        .stringListContains(
                            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                            packageName,
                        ),
            )
            if (getIntent().hasExtra("linkedPackages")) {
                // Multiple apps should be unfrozen here
                val packages: Array<String?> =
                    getIntent()
                        .getStringExtra("linkedPackages")!!
                        .split(",".toRegex())
                        .dropLastWhile { it.isEmpty() }
                        .toTypedArray()
                val packagesShouldFreeze = BooleanArray(packages.size)

                for (i in packages.indices) {
                    // Apps in linkedPackages may also need to be auto-frozen
                    // thus, we loop through them and fetch the settings
                    packagesShouldFreeze[i] =
                        SettingsManager.instance.autoFreezeServiceEnabled &&
                        LocalStorageManager.instance
                            .stringListContains(
                                LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                                packages[i],
                            )
                }
                intent.putExtra("linkedPackages", packages)
                intent.putExtra("linkedPackagesShouldFreeze", packagesShouldFreeze)
            }
            startActivity(intent)
            finish()
            return
        }

        // If we have multiple linked apps to unfreeze before launching the main one
        if (getIntent().hasExtra("linkedPackages")) {
            val packages = getIntent().getStringArrayExtra("linkedPackages")
            val packagesShouldFreeze =
                getIntent().getBooleanArrayExtra("linkedPackagesShouldFreeze")

            for (i in packages!!.indices) {
                // Unfreeze everything
                mPolicyManager!!.setApplicationHidden(
                    ComponentName(this, WorkAlcoveDeviceAdminReceiver::class.java),
                    packages[i],
                    false,
                )
                // Register freeze service
                if (packagesShouldFreeze!![i]) {
                    registerAppToFreeze(packages[i])
                }
            }
        }

        // Here is the main package to launch
        val packageName = getIntent().getStringExtra("packageName")

        // Unfreeze the app first
        mPolicyManager!!.setApplicationHidden(
            ComponentName(this, WorkAlcoveDeviceAdminReceiver::class.java),
            packageName,
            false,
        )
        val unfrozenList = buildList {
            packageName?.let { add(it) }
            getIntent().getStringArrayExtra("linkedPackages")?.filterNotNull()?.let { addAll(it) }
        }
        Utility.notifyShortcutLabelsChanged(this, unfrozenList, frozen = false)

        // Query the start intent
        val launchIntent = getPackageManager().getLaunchIntentForPackage(packageName!!)

        if (launchIntent != null) {
            if (getIntent().getBooleanExtra("shouldFreeze", false)) {
                registerAppToFreeze(packageName)
            }
            if (SettingsManager.instance.appWatcherEnabled) {
                val appLabel =
                    runCatching {
                        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
                    }.getOrDefault(packageName)
                AppWatcherNotification.show(this, packageName, appLabel)
            }
            startActivity(launchIntent)
        } else {
            // Acknowledge the user that the application cannot be launched
            Toast
                .makeText(
                    this,
                    getString(R.string.launch_app_fail, packageName),
                    Toast.LENGTH_SHORT,
                ).show()
        }

        finish()
    }

    private fun registerAppToFreeze(packageName: String?) {
        FreezeService.registerAppToFreeze(packageName)
        startService(Intent(this, FreezeService::class.java))
    }

    private fun actionPublicFreezeAll() {
        // For now we only support freezing apps in work profile
        // so forward this to DummyActivity in work profile
        // after loading the full list to freeze
        if (!mIsProfileOwner) {
            val intent: Intent = Intent(FREEZE_ALL_IN_LIST)
            Utility.transferIntentToProfile(this, intent)
            val list =
                LocalStorageManager.instance
                    .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE)
            intent.putExtra("list", list)
            startActivity(intent)
            finish()
        } else {
            throw RuntimeException("unimplemented")
        }
    }

    private fun actionFreezeAllInList() {
        if (mIsProfileOwner) {
            val list = getIntent().getStringArrayExtra("list")
            for (pkg in list!!) {
                mPolicyManager!!.setApplicationHidden(
                    ComponentName(this, WorkAlcoveDeviceAdminReceiver::class.java),
                    pkg,
                    true,
                )
            }
            Utility.notifyShortcutLabelsChanged(this, list.toList(), frozen = true)
            stopService(Intent(this, FreezeService::class.java)) // Stop the auto-freeze service
            Toast.makeText(this, R.string.freeze_all_success, Toast.LENGTH_SHORT).show()
            finish()
        } else {
            finish()
        }
    }

    private fun actionStartFileShuttle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // This requires the permission WRITE_EXTERNAL_STORAGE
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                doStartFileShuttle()
            } else {
                mLegacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        } else {
            // The all file access permission should have been granted when enabling File Shuttle
            // since Android R.
            if (Utility.checkAllFileAccessPermission() && Utility.checkSystemAlertPermission(this)) {
                doStartFileShuttle()
            } else {
                finish()
            }
        }
    }

    private fun doStartFileShuttle() {
        (getApplication() as WorkAlcoveApplication).bindFileShuttleService(
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    val shuttle = IFileShuttleService.Stub.asInterface(service)
                    val callback =
                        IFileShuttleServiceCallback.Stub.asInterface(
                            getIntent().getBundleExtra("extra")!!.getBinder("callback"),
                        )
                    try {
                        callback.callback(shuttle)
                    } catch (e: RemoteException) {
                        // Do Nothing
                    }

                    finish()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    // Do Nothing
                }
            },
        )
    }

    private fun actionSetPackagesHidden(hidden: Boolean) {
        if (mIsProfileOwner) {
            val packages = getIntent().getStringArrayExtra("packages").orEmpty()
            val admin = ComponentName(this, WorkAlcoveDeviceAdminReceiver::class.java)
            for (pkg in packages) {
                if (pkg.isNotBlank()) {
                    mPolicyManager!!.setApplicationHidden(admin, pkg, hidden)
                    if (hidden) {
                        AppWatcherNotification.cancel(this, pkg)
                    } else if (SettingsManager.instance.appWatcherEnabled) {
                        AppWatcherNotification.show(this, pkg, pkg)
                    }
                }
            }
            Utility.notifyShortcutLabelsChanged(this, packages.toList(), frozen = hidden)
            setResult(RESULT_OK)
        }
        finish()
    }

    private fun actionSyncShortcutLabels() {
        if (!mIsProfileOwner) {
            val packages = getIntent().getStringArrayExtra("packages").orEmpty()
            val frozen = getIntent().getBooleanExtra("frozen", false)
            if (packages.isNotEmpty()) {
                Utility.updatePinnedShortcutLabels(this, packages.associateWith { frozen })
            }
        }
        finish()
    }

    private fun actionSetPackagesSuspended(suspended: Boolean) {
        if (mIsProfileOwner) {
            val packages = getIntent().getStringArrayExtra("packages").orEmpty().filter { it.isNotBlank() }.toTypedArray()
            if (packages.isNotEmpty()) {
                val admin = ComponentName(this, WorkAlcoveDeviceAdminReceiver::class.java)
                mPolicyManager!!.setPackagesSuspended(admin, packages, suspended)
            }
            setResult(RESULT_OK)
        }
        finish()
    }

    private fun actionSynchronizePreference() {
        val name = getIntent().getStringExtra("name")
        if (getIntent().hasExtra("boolean")) {
            LocalStorageManager.instance
                .setBoolean(name, getIntent().getBooleanExtra("boolean", false))
        } else if (getIntent().hasExtra("int")) {
            LocalStorageManager.instance
                .setInt(name, getIntent().getIntExtra("int", Int.MIN_VALUE))
        } else if (getIntent().hasExtra("string")) {
            LocalStorageManager.instance
                .setString(name, getIntent().getStringExtra("string"))
        }
        SettingsManager.instance.applyAll()
        if (mIsProfileOwner) {
            Utility.enforceWorkProfilePolicies(this)
            Utility.enforceUserRestrictions(this)
        }
        finish()
    }

    companion object {
        val FINALIZE_PROVISION: String = BuildConfig.APPLICATION_ID + ".action.FINALIZE_PROVISION"
        val START_SERVICE: String = BuildConfig.APPLICATION_ID + ".action.START_SERVICE"
        val TRY_START_SERVICE: String = BuildConfig.APPLICATION_ID + ".action.TRY_START_SERVICE"
        val INSTALL_PACKAGE: String = BuildConfig.APPLICATION_ID + ".action.INSTALL_PACKAGE"
        val UNINSTALL_PACKAGE: String = BuildConfig.APPLICATION_ID + ".action.UNINSTALL_PACKAGE"
        val UNFREEZE_AND_LAUNCH: String = BuildConfig.APPLICATION_ID + ".action.UNFREEZE_AND_LAUNCH"
        val PUBLIC_UNFREEZE_AND_LAUNCH: String =
            BuildConfig.APPLICATION_ID + ".action.PUBLIC_UNFREEZE_AND_LAUNCH"
        val PUBLIC_FREEZE_ALL: String = BuildConfig.APPLICATION_ID + ".action.PUBLIC_FREEZE_ALL"
        val FREEZE_ALL_IN_LIST: String = BuildConfig.APPLICATION_ID + ".action.FREEZE_ALL_IN_LIST"

        // If we use the same intent for parent -> profile and profile -> parent, the user will
        // be prompted with the action chooser with only one choice in it when the intent is
        // forwarded by Utility.transferIntentToProfile()
        // This is a bad experience, so we use two to avoid this.
        val START_FILE_SHUTTLE: String = BuildConfig.APPLICATION_ID + ".action.START_FILE_SHUTTLE"
        val START_FILE_SHUTTLE_2: String =
            BuildConfig.APPLICATION_ID + ".action.START_FILE_SHUTTLE_2"
        val SYNCHRONIZE_PREFERENCE: String =
            BuildConfig.APPLICATION_ID + ".action.SYNCHRONIZE_PREFERENCE"
        val PACKAGEINSTALLER_CALLBACK: String =
            BuildConfig.APPLICATION_ID + ".action.PACKAGEINSTALLER_CALLBACK"
        val FREEZE_PACKAGES: String = BuildConfig.APPLICATION_ID + ".action.FREEZE_PACKAGES"
        val UNFREEZE_PACKAGES: String = BuildConfig.APPLICATION_ID + ".action.UNFREEZE_PACKAGES"
        val SUSPEND_PACKAGES: String = BuildConfig.APPLICATION_ID + ".action.SUSPEND_PACKAGES"
        val UNSUSPEND_PACKAGES: String = BuildConfig.APPLICATION_ID + ".action.UNSUSPEND_PACKAGES"
        val SYNC_SHORTCUT_LABELS: String = BuildConfig.APPLICATION_ID + ".action.SYNC_SHORTCUT_LABELS"

        // Only these actions are allowed without a valid signature
        private val ACTIONS_ALLOWED_WITHOUT_SIGNATURE: MutableList<String?> =
            Arrays.asList<String?>(
                FINALIZE_PROVISION,
                PUBLIC_FREEZE_ALL,
                PUBLIC_UNFREEZE_AND_LAUNCH,
            )

        // Only these actions are allowed to be called from the same process (pre-registered)
        // without a valid signature
        private val ACTIONS_ALLOWED_WITHOUT_SIGNATURE_SAME_PROCESS: MutableList<String?> =
            Arrays.asList<String?>(
                INSTALL_PACKAGE,
                UNINSTALL_PACKAGE,
                UNFREEZE_AND_LAUNCH,
            )

        private var sHasRequestedPermission = false
        private var sHasSuppressedWorkLauncherComponents = false

        // A state variable to record the last time DummyActivity was informed that someone
        // in the same process needs to call an action without signature
        // Since they must be in the same process as DummyActivity, it will be totally fine
        // to share a memory state
        @Volatile
        private var sLastSameProcessRequest: Long = -1

        // Register that an intent will be sent to this Activity without signature
        // from the same process. Each registration is allowed for at most 5 seconds.
        @Synchronized
        fun registerSameProcessRequest(intent: Intent) {
            sLastSameProcessRequest = Date().getTime()
            intent.putExtra("is_same_process", true)
        }

        @Synchronized
        private fun checkSameProcessRequest(intent: Intent): Boolean {
            if (!intent.getBooleanExtra("is_same_process", false)) return false
            if (sLastSameProcessRequest == -1L) return false

            val ret =
                Date().getTime() - sLastSameProcessRequest <= 5000 && // Timeout 5s
                    ACTIONS_ALLOWED_WITHOUT_SIGNATURE_SAME_PROCESS.contains(intent.getAction())
            if (ret) {
                sLastSameProcessRequest = -1 // Revoke the registered request
            }

            return ret
        }

        private val sPendingIntentRequestCode = AtomicInteger(1000)

        fun mapPackageInstallerStatusToResult(status: Int): Int =
            if (status == PackageInstaller.STATUS_SUCCESS) {
                RESULT_OK
            } else {
                RESULT_CANCELED
            }

        fun buildPendingIntentFlags(sdkInt: Int): Int =
            (
                PendingIntent.FLAG_UPDATE_CURRENT
                    or (if (sdkInt >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            )

        @Suppress("deprecation")
        private fun getParcelableUriExtra(
            intent: Intent,
            key: String?,
        ): Uri? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return intent.getParcelableExtra<Uri?>(key, Uri::class.java)
            }
            return intent.getParcelableExtra<Uri?>(key)
        }

        @Suppress("deprecation")
        private fun getParcelableIntentExtra(
            intent: Intent,
            key: String?,
        ): Intent? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return intent.getParcelableExtra<Intent?>(key, Intent::class.java)
            }
            return intent.getParcelableExtra<Intent?>(key)
        }
    }
}
