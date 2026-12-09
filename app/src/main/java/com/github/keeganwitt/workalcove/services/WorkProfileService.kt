package com.github.keeganwitt.workalcove.services

import android.Manifest
import android.app.Activity
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.RestrictionEntry
import android.content.RestrictionsManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.app.ServiceCompat
import com.github.keeganwitt.workalcove.receivers.WorkAlcoveDeviceAdminReceiver
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.WorkAlcoveApplication
import com.github.keeganwitt.workalcove.core.CriticalPackages
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import com.github.keeganwitt.workalcove.util.FileProviderProxy
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.UriForwardProxy
import com.github.keeganwitt.workalcove.util.Utility
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.stream.Collectors

class WorkProfileService : Service() {
    private var mPolicyManager: DevicePolicyManager? = null
    private var mIsProfileOwner = false
    private var mPackageManager: PackageManager? = null
    private var mAdminComponent: ComponentName? = null

    // When we need to start an activity, we need something else to do it for us
    // as per background limitation of Android 10
    // We mostly need this for app cloning / installation
    // (we could probably just invoke DummyActivity directly from the other side,
    //  but there are cases where DummyActivity isn't needed, e.g. when cloning
    //  system applications. These cases can be handled without DummyActivity
    //  and without any visual interference.)
    // Note that this proxy can only start activity that is accessible to the
    // main profile and within the application itself.
    private var mStartActivityProxy: IStartActivityProxy? = null
    private val mBinder: IWorkProfileService.Stub =
        object : IWorkProfileService.Stub() {
            override fun ping() {
                // Do nothing, just let the other side know we are alive
            }

            override fun stopWorkProfileService(kill: Boolean) {
                // dirty: just wait for some time and kill this service itself
                Thread(
                    Runnable {
                        try {
                            Thread.sleep(1)
                        } catch (e: Exception) {
                        }
                        (getApplication() as WorkAlcoveApplication).unbindWorkProfileService()
                        if (kill && !(mIsProfileOwner && FreezeService.hasPendingAppToFreeze())) {
                            // Just kill the entire process if this signal is received and the process has nothing to do
                            System.exit(0)
                        }
                    },
                ).start()
            }

            override fun getApps(
                callback: IGetAppsCallback,
                showAll: Boolean,
            ) {
                Thread(
                    Runnable {
                        val pmFlags =
                            PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
                        val packageManager = checkNotNull(mPackageManager)
                        val list =
                            getInstalledApplications(pmFlags)
                                .asSequence()
                                .filter { it.packageName != this@WorkProfileService.packageName }
                                .filter { app ->
                                    val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                                    val isHidden = isHidden(app.packageName)
                                    val isInstalled = (app.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                                    val canLaunch = packageManager.getLaunchIntentForPackage(app.packageName) != null
                                    showAll || (!isSystem && isInstalled) || isHidden || canLaunch
                                }.map { app ->
                                    val perms = getRequestedPermissions(app.packageName)
                                    val hasQueryAll =
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                                            Manifest.permission.QUERY_ALL_PACKAGES in perms
                                    val hasManageStorage =
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                                            Manifest.permission.MANAGE_EXTERNAL_STORAGE in perms
                                    ApplicationInfoWrapper(app)
                                        .loadLabel(packageManager)
                                        .setHidden(isHidden(app.packageName))
                                        .setSuspended(isSuspended(app.packageName))
                                        .setCapabilities(
                                            queryAllPackages = hasQueryAll,
                                            manageExternalStorage = hasManageStorage,
                                            critical = CriticalPackages.isCritical(app.packageName),
                                        )
                                }
                                // Sort hidden apps at the last
                                .sortedWith(compareBy({ it.isHidden }, { it.label }))
                                .toList()
                        try {
                            callback.callback(list)
                        } catch (e: RemoteException) {
                            // Do Nothing
                        }
                    },
                ).start()
            }

            override fun loadIcon(
                info: ApplicationInfoWrapper,
                callback: ILoadIconCallback,
            ) {
                Thread(
                    Runnable {
                        val icon =
                            Utility.drawableToBitmap(checkNotNull(info.info).loadUnbadgedIcon(mPackageManager))
                        try {
                            callback.callback(icon)
                        } catch (e: RemoteException) {
                            // Do Nothing
                        }
                    },
                ).start()
            }

            @Throws(RemoteException::class)
            override fun installApp(
                app: ApplicationInfoWrapper,
                callback: IAppInstallCallback,
            ) {
                if (!app.isSystem) {
                    // Installing a non-system app requires firing up PackageInstaller
                    // Delegate this operation to DummyActivity because
                    // Only it can receive a result
                    val intent: Intent = Intent(DummyActivity.INSTALL_PACKAGE)
                    intent.setComponent(ComponentName(this@WorkProfileService, DummyActivity::class.java))
                    intent.putExtra("package", app.packageName)
                    intent.putExtra("apk", app.sourceDir)
                    intent.putExtra("split_apks", app.splitApks)

                    // Send the callback to the DummyActivity
                    val callbackExtra = Bundle()
                    callbackExtra.putBinder("callback", callback.asBinder())
                    intent.putExtra("callback", callbackExtra)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    launchActivityForResult(intent, callback)
                } else {
                    if (mIsProfileOwner) {
                        // We can only enable system apps in our own profile
                        mPolicyManager!!.enableSystemApp(
                            mAdminComponent,
                            app.packageName,
                        )

                        // Also set the hidden state to false.
                        mPolicyManager!!.setApplicationHidden(
                            mAdminComponent,
                            app.packageName,
                            false,
                        )

                        callback.callback(Activity.RESULT_OK)
                    } else {
                        callback.callback(RESULT_CANNOT_INSTALL_SYSTEM_APP)
                    }
                }
            }

            @Throws(RemoteException::class)
            override fun installApk(
                uriForwarder: UriForwardProxy?,
                callback: IAppInstallCallback,
            ) {
                // Directly install an APK through a given Fd
                // instead of installing an existing one
                val intent: Intent = Intent(DummyActivity.INSTALL_PACKAGE)
                intent.setComponent(ComponentName(this@WorkProfileService, DummyActivity::class.java))
                // Generate a content Uri pointing to the Fd
                // DummyActivity is expected to release the Fd after finishing
                val uri: Uri? = FileProviderProxy.setUriForwardProxy(uriForwarder, "apk")
                intent.putExtra("direct_install_apk", uri)

                // Send the callback to the DummyActivity
                val callbackExtra = Bundle()
                callbackExtra.putBinder("callback", callback.asBinder())
                intent.putExtra("callback", callbackExtra)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                launchActivityForResult(intent, callback)
            }

            @Throws(RemoteException::class)
            override fun uninstallApp(
                app: ApplicationInfoWrapper,
                callback: IAppInstallCallback,
            ) {
                if (!app.isSystem) {
                    // Similarly, fire up DummyActivity to do uninstallation for us
                    val intent: Intent = Intent(DummyActivity.UNINSTALL_PACKAGE)
                    intent.setComponent(ComponentName(this@WorkProfileService, DummyActivity::class.java))
                    intent.putExtra("package", app.packageName)

                    // Send the callback to the DummyActivity
                    val callbackExtra = Bundle()
                    callbackExtra.putBinder("callback", callback.asBinder())
                    intent.putExtra("callback", callbackExtra)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    launchActivityForResult(intent, callback)
                } else {
                    if (mIsProfileOwner) {
                        // This is essentially the same as disabling the system app
                        // There is no way to reverse the "enableSystemApp" operation here
                        mPolicyManager!!.setApplicationHidden(
                            mAdminComponent,
                            app.packageName,
                            true,
                        )
                        callback.callback(Activity.RESULT_OK)
                    } else {
                        callback.callback(RESULT_CANNOT_INSTALL_SYSTEM_APP)
                    }
                }
            }

            override fun freezeApp(app: ApplicationInfoWrapper) {
                require(mIsProfileOwner) { "Cannot freeze app without being profile owner" }

                mPolicyManager!!.setApplicationHidden(
                    mAdminComponent,
                    app.packageName,
                    true,
                )
            }

            override fun unfreezeApp(app: ApplicationInfoWrapper) {
                require(mIsProfileOwner) { "Cannot unfreeze app without being profile owner" }

                mPolicyManager!!.setApplicationHidden(
                    mAdminComponent,
                    app.packageName,
                    false,
                )
                if (SettingsManager.instance.appWatcherEnabled) {
                    AppWatcherNotification.show(this@WorkProfileService, app.packageName, app.label ?: app.packageName)
                }
            }

            override fun suspendApp(app: ApplicationInfoWrapper) {
                require(mIsProfileOwner) { "Cannot suspend app without being profile owner" }
                mPolicyManager!!.setPackagesSuspended(mAdminComponent, arrayOf(app.packageName), true)
            }

            override fun unsuspendApp(app: ApplicationInfoWrapper) {
                require(mIsProfileOwner) { "Cannot unsuspend app without being profile owner" }
                mPolicyManager!!.setPackagesSuspended(mAdminComponent, arrayOf(app.packageName), false)
            }

            override fun batchFreezeApps(packageNames: MutableList<String>?) {
                require(mIsProfileOwner) { "Cannot freeze apps without being profile owner" }
                for (pkg in packageNames.orEmpty()) {
                    mPolicyManager!!.setApplicationHidden(mAdminComponent, pkg, true)
                }
            }

            override fun batchUnfreezeApps(packageNames: MutableList<String>?) {
                require(mIsProfileOwner) { "Cannot unfreeze apps without being profile owner" }
                for (pkg in packageNames.orEmpty()) {
                    mPolicyManager!!.setApplicationHidden(mAdminComponent, pkg, false)
                }
            }

            override fun batchSuspendApps(
                packageNames: MutableList<String>?,
                suspend: Boolean,
            ) {
                require(mIsProfileOwner) { "Cannot suspend apps without being profile owner" }
                val pkgs = packageNames.orEmpty().toTypedArray()
                if (pkgs.isNotEmpty()) {
                    mPolicyManager!!.setPackagesSuspended(mAdminComponent, pkgs, suspend)
                }
            }

            override fun renameWorkProfile(name: String?) {
                require(mIsProfileOwner) { "Cannot rename profile without being profile owner" }
                val trimmed = name?.trim().orEmpty()
                LocalStorageManager.instance.setString(LocalStorageManager.PREF_WORK_PROFILE_NAME, trimmed)
                if (trimmed.isNotEmpty()) {
                    mPolicyManager!!.setProfileName(mAdminComponent!!, trimmed)
                }
            }

            override fun repairWorkProfile() {
                require(mIsProfileOwner) { "Cannot repair profile without being profile owner" }
                Utility.enforceWorkProfilePolicies(this@WorkProfileService)
                Utility.enforceUserRestrictions(this@WorkProfileService)
                SettingsManager.instance.applyAll()
            }

            override fun destroyWorkProfile() {
                require(mIsProfileOwner) { "Cannot destroy profile without being profile owner" }
                mPolicyManager!!.wipeData(0)
            }

            override fun hasUsageStatsPermission(): Boolean = Utility.checkUsageStatsPermission(this@WorkProfileService)

            override fun hasSystemAlertPermission(): Boolean = Utility.checkSystemAlertPermission(this@WorkProfileService)

            override fun hasAllFileAccessPermission(): Boolean {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    return false
                }
                return Utility.checkAllFileAccessPermission()
            }

            override fun hasInstallPackagesPermission(): Boolean = mPackageManager!!.canRequestPackageInstalls()

            override fun getCrossProfileWidgetProviders(): MutableList<String?> {
                check(mIsProfileOwner) { "Cannot access cross-profile widget providers without being profile owner" }
                return mPolicyManager!!.getCrossProfileWidgetProviders(mAdminComponent)
            }

            @Suppress("deprecation")
            override fun setCrossProfileWidgetProviderEnabled(
                pkgName: String?,
                enabled: Boolean,
            ): Boolean {
                check(mIsProfileOwner) { "Cannot access cross-profile widget providers without being profile owner" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                    val packages =
                        HashSet<String?>(mPolicyManager!!.getCrossProfileWidgetProviders(mAdminComponent))
                    val changed: Boolean = updateWidgetProviderAllowlist(packages, pkgName, enabled)
                    if (changed) {
                        mPolicyManager!!.setCrossProfileWidgetProviders(packages)
                    }
                    return changed
                }
                if (enabled) {
                    return mPolicyManager!!.addCrossProfileWidgetProvider(mAdminComponent, pkgName)
                } else {
                    return mPolicyManager!!.removeCrossProfileWidgetProvider(mAdminComponent, pkgName)
                }
            }

            override fun setStartActivityProxy(proxy: IStartActivityProxy?) {
                mStartActivityProxy = proxy
            }

            @Throws(RemoteException::class)
            override fun getCrossProfilePackages(): MutableList<String?> {
                check(mIsProfileOwner) { "Cannot access cross-profile packages without being profile owner" }
                check(
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                ) { "Cross-profile packages support is only available on Android 11 and later" }
                return ArrayList<String?>(mPolicyManager!!.getCrossProfilePackages(mAdminComponent!!))
            }

            @Throws(RemoteException::class)
            override fun setCrossProfilePackages(packages: MutableList<String?>) {
                check(mIsProfileOwner) { "Cannot access cross-profile packages without being profile owner" }
                check(
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                ) { "Cross-profile packages support is only available on Android 11 and later" }
                mPolicyManager!!.setCrossProfilePackages(mAdminComponent!!, HashSet<String?>(packages))
            }

            override fun getManagedApplicationRestrictions(packageName: String?): Bundle {
                check(mIsProfileOwner) { "Application restrictions require profile owner access" }

                val result = Bundle()
                val configured: Bundle? =
                    mPolicyManager!!.getApplicationRestrictions(mAdminComponent, packageName)
                result.putBundle("values", configured ?: Bundle())

                val schema = ArrayList<Bundle?>()
                val entries =
                    checkNotNull(getSystemService(RestrictionsManager::class.java))
                        .getManifestRestrictions(packageName)
                if (entries != null) {
                    for (entry in entries) {
                        val item = Bundle()
                        item.putString("key", entry.getKey())
                        item.putString("title", entry.getTitle())
                        item.putString("description", entry.getDescription())
                        item.putInt("type", entry.getType())
                        item.putBoolean("defaultBoolean", entry.getSelectedState())
                        item.putInt("defaultInteger", entry.getIntValue())
                        item.putString("defaultString", entry.getSelectedString())
                        item.putStringArray("defaultStrings", entry.getAllSelectedStrings())
                        item.putStringArray("choiceEntries", entry.getChoiceEntries())
                        item.putStringArray("choiceValues", entry.getChoiceValues())
                        schema.add(item)
                    }
                }
                result.putParcelableArrayList("schema", schema)
                return result
            }

            override fun setManagedApplicationRestrictions(
                packageName: String?,
                restrictions: Bundle?,
            ) {
                check(mIsProfileOwner) { "Application restrictions require profile owner access" }
                mPolicyManager!!.setApplicationRestrictions(mAdminComponent, packageName, restrictions)
            }

            override fun getPermissionSupervisionApps(permission: String?): Bundle {
                check(mIsProfileOwner) { "Permission supervision requires profile owner access" }
                val targetPermission = permission.orEmpty()
                val pm = checkNotNull(mPackageManager)
                val dpm = checkNotNull(mPolicyManager)
                val admin = checkNotNull(mAdminComponent)
                val pkgNames = ArrayList<String>()
                val labels = ArrayList<String>()
                val systemFlags = ArrayList<Boolean>()
                val deniedFlags = ArrayList<Boolean>()
                val grantedFlags = ArrayList<Boolean>()

                val pmFlags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
                for (app in getInstalledApplications(pmFlags)) {
                    if (app.packageName == this@WorkProfileService.packageName) continue
                    val requested = getRequestedPermissions(app.packageName)
                    if (targetPermission !in requested) continue
                    pkgNames.add(app.packageName)
                    labels.add(pm.getApplicationLabel(app).toString())
                    systemFlags.add((app.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                    val state = dpm.getPermissionGrantState(admin, app.packageName, targetPermission)
                    deniedFlags.add(state == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED)
                    grantedFlags.add(pm.checkPermission(targetPermission, app.packageName) == PackageManager.PERMISSION_GRANTED)
                }

                return Bundle().apply {
                    putStringArrayList("packageNames", pkgNames)
                    putStringArrayList("labels", labels)
                    putBooleanArray("isSystem", systemFlags.toBooleanArray())
                    putBooleanArray("isDenied", deniedFlags.toBooleanArray())
                    putBooleanArray("isGranted", grantedFlags.toBooleanArray())
                }
            }

            override fun setAppPermissionDenied(
                packageName: String?,
                permission: String?,
                denied: Boolean,
            ): Boolean {
                check(mIsProfileOwner) { "Permission supervision requires profile owner access" }
                if (packageName.isNullOrEmpty() || permission.isNullOrEmpty()) return false
                val grantState =
                    if (denied) {
                        DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
                    } else {
                        DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
                    }
                return runCatching {
                    mPolicyManager!!.setPermissionGrantState(mAdminComponent!!, packageName, permission, grantState)
                }.getOrDefault(false)
            }

            override fun batchRevokePermissionForUserApps(permission: String?): Int {
                check(mIsProfileOwner) { "Permission supervision requires profile owner access" }
                if (permission.isNullOrEmpty()) return 0
                val dpm = checkNotNull(mPolicyManager)
                val admin = checkNotNull(mAdminComponent)
                val pmFlags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
                var count = 0
                for (app in getInstalledApplications(pmFlags)) {
                    if (app.packageName == this@WorkProfileService.packageName) continue
                    if ((app.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
                    if (permission !in getRequestedPermissions(app.packageName)) continue
                    val ok =
                        runCatching {
                            dpm.setPermissionGrantState(
                                admin,
                                app.packageName,
                                permission,
                                DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
                            )
                        }.getOrDefault(false)
                    if (ok) count++
                }
                return count
            }

            override fun getImageCaptureProviders(): Bundle {
                val pm = checkNotNull(mPackageManager)
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                val activities =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.queryIntentActivities(
                            intent,
                            PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                        )
                    } else {
                        @Suppress("deprecation")
                        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    }
                val components = ArrayList<String>()
                val labels = ArrayList<String>()
                for (ri in activities) {
                    val cn = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                    components.add(cn.flattenToString())
                    labels.add(ri.loadLabel(pm).toString())
                }
                return Bundle().apply {
                    putStringArrayList("components", components)
                    putStringArrayList("labels", labels)
                }
            }

            override fun setImageCaptureProvider(flattenedComponent: String?) {
                check(mIsProfileOwner) { "Image capture provider locking requires profile owner access" }
                val previous = LocalStorageManager.instance.getString(LocalStorageManager.PREF_IMAGE_CAPTURE_PROVIDER)
                if (!previous.isNullOrBlank()) {
                    ComponentName.unflattenFromString(previous)?.let { prevComponent ->
                        runCatching {
                            mPolicyManager!!.clearPackagePersistentPreferredActivities(
                                mAdminComponent!!,
                                prevComponent.packageName,
                            )
                        }
                    }
                }
                val trimmed = flattenedComponent?.trim().orEmpty()
                LocalStorageManager.instance.setString(LocalStorageManager.PREF_IMAGE_CAPTURE_PROVIDER, trimmed)
                if (trimmed.isNotEmpty()) {
                    ComponentName.unflattenFromString(trimmed)?.let { component ->
                        val filter = IntentFilter(MediaStore.ACTION_IMAGE_CAPTURE)
                        filter.addCategory(Intent.CATEGORY_DEFAULT)
                        mPolicyManager!!.addPersistentPreferredActivity(mAdminComponent!!, filter, component)
                    }
                }
            }

            override fun sendFileToWorkDownloads(
                uriForwarder: UriForwardProxy?,
                displayName: String?,
                mimeType: String?,
            ): Boolean {
                if (uriForwarder == null) return false
                val safeName = sanitizeDownloadName(displayName)
                val resolvedMime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                return try {
                    val pfd = uriForwarder.open("r") ?: return false
                    pfd.use { fd ->
                        ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                            writeStreamToWorkDownloads(input, safeName, resolvedMime)
                        }
                    }
                } catch (_: Exception) {
                    false
                }
            }

            override fun setAdbSecure(enabled: Boolean): Boolean {
                check(mIsProfileOwner) { "ADB Secure requires profile owner access" }
                LocalStorageManager.instance.setBoolean(LocalStorageManager.PREF_ADB_SECURE, enabled)
                return runCatching {
                    if (enabled) {
                        mPolicyManager!!.addUserRestriction(mAdminComponent!!, UserManager.DISALLOW_DEBUGGING_FEATURES)
                    } else {
                        mPolicyManager!!.clearUserRestriction(mAdminComponent!!, UserManager.DISALLOW_DEBUGGING_FEATURES)
                    }
                    true
                }.getOrDefault(false)
            }

            override fun setUsbFileTransferBlocked(blocked: Boolean): Boolean {
                check(mIsProfileOwner) { "USB file transfer restriction requires profile owner access" }
                return try {
                    if (blocked) {
                        mPolicyManager!!.addUserRestriction(mAdminComponent!!, UserManager.DISALLOW_USB_FILE_TRANSFER)
                    } else {
                        mPolicyManager!!.clearUserRestriction(mAdminComponent!!, UserManager.DISALLOW_USB_FILE_TRANSFER)
                    }
                    LocalStorageManager.instance.setBoolean(LocalStorageManager.PREF_BLOCK_USB_FILE_TRANSFER, blocked)
                    true
                } catch (_: SecurityException) {
                    false
                }
            }

            override fun isUsbFileTransferRestrictionSupported(): Boolean {
                if (!mIsProfileOwner) return false
                val currentlyBlocked = LocalStorageManager.instance.getBoolean(LocalStorageManager.PREF_BLOCK_USB_FILE_TRANSFER)
                return try {
                    if (currentlyBlocked) {
                        mPolicyManager!!.addUserRestriction(mAdminComponent!!, UserManager.DISALLOW_USB_FILE_TRANSFER)
                    } else {
                        mPolicyManager!!.clearUserRestriction(mAdminComponent!!, UserManager.DISALLOW_USB_FILE_TRANSFER)
                    }
                    true
                } catch (_: SecurityException) {
                    false
                }
            }

            override fun openAppDetails(packageName: String?) {
                if (packageName.isNullOrEmpty()) return
                val intent =
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                runCatching { startActivity(intent) }
            }
        }

    override fun onCreate() {
        mPolicyManager = getSystemService(DevicePolicyManager::class.java)
        mPackageManager = getPackageManager()
        mIsProfileOwner = mPolicyManager!!.isProfileOwnerApp(getPackageName())
        mAdminComponent =
            ComponentName(getApplicationContext(), WorkAlcoveDeviceAdminReceiver::class.java)
    }

    @Suppress("deprecation")
    private fun getInstalledApplications(flags: Int): List<ApplicationInfo> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return mPackageManager!!.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(
                    flags.toLong(),
                ),
            )
        }
        return mPackageManager!!.getInstalledApplications(flags)
    }

    private fun launchActivityForResult(
        intent: Intent,
        callback: IAppInstallCallback,
    ) {
        if (mStartActivityProxy == null) {
            FileProviderProxy.clearForwardProxy()
            reportCancelled(callback)
            return
        }
        try {
            DummyActivity.registerSameProcessRequest(intent)
            mStartActivityProxy!!.startActivity(intent)
        } catch (e: RemoteException) {
            FileProviderProxy.clearForwardProxy()
            reportCancelled(callback)
        }
    }

    private fun reportCancelled(callback: IAppInstallCallback) {
        try {
            callback.callback(Activity.RESULT_CANCELED)
        } catch (ignored: RemoteException) {
            // The caller has already disconnected; nothing more can be reported.
        }
    }

    override fun onBind(intent: Intent): IBinder? {
        if (intent.getBooleanExtra("foreground", false)) {
            setForeground()
        }
        return mBinder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Stop our foreground notification (if it was created at all) when
        // all clients have disconnected.
        // This helps to ensure no notification is left when the Work Alcove activity
        // is closed.
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        return false
    }

    private fun isHidden(packageName: String?): Boolean =
        mIsProfileOwner && mPolicyManager!!.isApplicationHidden(mAdminComponent, packageName)

    private fun isSuspended(packageName: String?): Boolean {
        if (!mIsProfileOwner || packageName.isNullOrEmpty()) return false
        return runCatching {
            mPolicyManager!!.isPackageSuspended(mAdminComponent!!, packageName)
        }.getOrDefault(false)
    }

    @Suppress("deprecation")
    private fun getRequestedPermissions(packageName: String): Set<String> {
        val pm = mPackageManager ?: return emptySet()
        return runCatching {
            val flags =
                PackageManager.GET_PERMISSIONS or
                    PackageManager.MATCH_DISABLED_COMPONENTS or
                    PackageManager.MATCH_UNINSTALLED_PACKAGES
            val pkgInfo: PackageInfo =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    pm.getPackageInfo(packageName, flags)
                }
            pkgInfo.requestedPermissions?.toSet().orEmpty()
        }.getOrDefault(emptySet())
    }

    private fun writeStreamToWorkDownloads(
        input: java.io.InputStream,
        displayName: String,
        mimeType: String,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values =
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Work Alcove")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            return try {
                resolver.openOutputStream(uri)?.use { out ->
                    Utility.pipe(input, out)
                } ?: return false
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (_: IOException) {
                resolver.delete(uri, null, null)
                false
            }
        }
        @Suppress("deprecation")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Work Alcove")
        if (!dir.exists() && !dir.mkdirs()) return false
        val target = File(dir, displayName)
        FileOutputStream(target).use { out -> Utility.pipe(input, out) }
        return true
    }

    private fun sanitizeDownloadName(name: String?): String {
        val cleaned = name?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        return cleaned.ifEmpty { "file_${System.currentTimeMillis()}" }
    }

    private fun setForeground() {
        startForeground(
            NOTIFICATION_ID,
            Utility.buildNotification(
                this,
                getString(R.string.app_name),
                getString(R.string.service_title),
                getString(R.string.service_desc),
                R.drawable.ic_notification_white_24dp,
            ),
        )
    }

    companion object {
        const val RESULT_CANNOT_INSTALL_SYSTEM_APP: Int = 100001

        private const val NOTIFICATION_ID = 0x49a11

        fun updateWidgetProviderAllowlist(
            packages: MutableSet<String?>,
            packageName: String?,
            enabled: Boolean,
        ): Boolean = if (enabled) packages.add(packageName) else packages.remove(packageName)
    }
}
