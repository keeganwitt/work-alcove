package com.github.keeganwitt.workalcove.util

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.admin.PackagePolicy
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentFilter.MalformedMimeTypeException
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.RequiresApi
import com.github.keeganwitt.workalcove.receivers.WorkAlcoveDeviceAdminReceiver
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.ShortcutLabelFormatter
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.ui.WelcomeModeActivity
import com.github.keeganwitt.workalcove.widgets.WorkProfileWidgetProvider
import java.io.BufferedReader
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.Arrays
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.Array
import kotlin.ByteArray
import kotlin.Exception
import kotlin.IllegalStateException
import kotlin.Throws
import kotlin.also
import kotlin.arrayOf

object Utility {
    private val SHORTCUT_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor()

    // Determine if the current app is the owner of the current profile
    // TODO: Replace all occurrences of duplicated code to call this function instead
    fun isProfileOwner(context: Context): Boolean =
        context
            .getSystemService<DevicePolicyManager?>(DevicePolicyManager::class.java)!!
            .isProfileOwnerApp(context.getPackageName())

    // Affiliate an Intent to another profile (i.e. the Work profile that we manage)
    // This method cares nothing about if the other profile even exists.
    // When there is no other profile, this method would just simply throw
    // an IndexOutOfBoundException
    // which can be caught and resolved.
    fun transferIntentToProfile(
        context: Context,
        intent: Intent,
    ) {
        transferIntentToProfileUnsigned(context, intent)
        // Add signature
        AuthenticationUtility.signIntent(intent)
    }

    fun transferIntentToProfileUnsigned(
        context: Context,
        intent: Intent,
    ) {
        val pm = context.getPackageManager()
        val info = pm.queryIntentActivities(intent, 0)
        val i =
            info
                .stream()
                .filter { r: ResolveInfo? -> r!!.activityInfo.packageName != context.getPackageName() }
                .findFirst()
        if (i.isPresent()) {
            intent.setComponent(
                ComponentName(
                    i.get().activityInfo.packageName,
                    i.get().activityInfo.name,
                ),
            )
        } else {
            throw IllegalStateException("Cannot find an intent in other profile")
        }
    }

    // Determine if the work profile is already available
    // If so, return true and set all the corresponding flags to true
    // This is for scenarios where the asynchronous part of the
    // setup process might be finished before the synchronous part
    fun isWorkProfileAvailable(context: Context): Boolean {
        val storage: LocalStorageManager = LocalStorageManager.instance
        val intent: Intent = Intent(DummyActivity.TRY_START_SERVICE)
        try {
            // DO NOT sign this request, because this won't be actually sent to work profile
            // If this is signed, and is the first request to be signed,
            // then the other side would never receive the auth_key
            transferIntentToProfileUnsigned(context, intent)
            storage.setBoolean(LocalStorageManager.PREF_IS_SETTING_UP, false)
            storage.setBoolean(LocalStorageManager.PREF_HAS_SETUP, true)
            return true
        } catch (e: IllegalStateException) {
            // If any exception is thrown, this means that the profile is not available
            return false
        }
    }

    // Enforce policies and configurations in the work profile
    fun enforceWorkProfilePolicies(context: Context) {
        val manager = context.getSystemService<DevicePolicyManager>(DevicePolicyManager::class.java)
        val adminComponent =
            ComponentName(context.getApplicationContext(), WorkAlcoveDeviceAdminReceiver::class.java)

        // Clear everything first to ensure our policies are set properly
        manager.clearCrossProfileIntentFilters(adminComponent)

        // Allow cross-profile intents for START_SERVICE
        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.START_SERVICE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.TRY_START_SERVICE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.UNFREEZE_AND_LAUNCH),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.FREEZE_ALL_IN_LIST),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.PUBLIC_FREEZE_ALL),
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        ) // Used by FreezeService in profile

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.FINALIZE_PROVISION),
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.START_FILE_SHUTTLE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.START_FILE_SHUTTLE_2),
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.SYNCHRONIZE_PREFERENCE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        // Needed by WorkProfileService and has to be proxied by the MainActivity in main profile
        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.INSTALL_PACKAGE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.UNINSTALL_PACKAGE),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.FREEZE_PACKAGES),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.UNFREEZE_PACKAGES),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.SUSPEND_PACKAGES),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.UNSUSPEND_PACKAGES),
            DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
        )

        manager.addCrossProfileIntentFilter(
            adminComponent,
            IntentFilter(DummyActivity.SYNC_SHORTCUT_LABELS),
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )

        // Allow ACTION_SEND and ACTION_SEND_MULTIPLE to cross from managed to parent
        val actionSendFilter = IntentFilter()
        actionSendFilter.addAction(Intent.ACTION_SEND)
        actionSendFilter.addAction(Intent.ACTION_SEND_MULTIPLE)
        try {
            actionSendFilter.addDataType("*/*")
        } catch (ignored: MalformedMimeTypeException) {
            // WTF?
        }
        actionSendFilter.addCategory(Intent.CATEGORY_DEFAULT)
        manager.addCrossProfileIntentFilter(
            adminComponent,
            actionSendFilter,
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )

        // Picker-based sharing is user mediated and independent from File Shuttle.
        if (SettingsManager.instance.crossProfilePickerEnabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
                (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2
                )
            ) {
                val photoPickerFilter = IntentFilter(MediaStore.ACTION_PICK_IMAGES)
                photoPickerFilter.addCategory(Intent.CATEGORY_DEFAULT)
                manager.addCrossProfileIntentFilter(
                    adminComponent,
                    photoPickerFilter,
                    DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED
                        or DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
                )
            }

            val documentPickerFilter = IntentFilter()
            documentPickerFilter.addAction(Intent.ACTION_GET_CONTENT)
            documentPickerFilter.addAction(Intent.ACTION_OPEN_DOCUMENT)
            documentPickerFilter.addCategory(Intent.CATEGORY_DEFAULT)
            documentPickerFilter.addCategory(Intent.CATEGORY_OPENABLE)
            try {
                documentPickerFilter.addDataType("*/*")
            } catch (ignored: MalformedMimeTypeException) {
                // Keep the picker filters if a vendor rejects this wildcard MIME type.
            }
            manager.addCrossProfileIntentFilter(
                adminComponent,
                documentPickerFilter,
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED
                    or DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT,
            )
        }

        // Browser intents are allowed from work profile to parent
        val browsableIntentFilter = IntentFilter(Intent.ACTION_VIEW)
        browsableIntentFilter.addCategory(Intent.CATEGORY_BROWSABLE)
        browsableIntentFilter.addDataScheme("http")
        browsableIntentFilter.addDataScheme("https")
        manager.addCrossProfileIntentFilter(
            adminComponent,
            browsableIntentFilter,
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )
        val browsableDefaultIntentFilter = IntentFilter(Intent.ACTION_VIEW)
        browsableDefaultIntentFilter.addCategory(Intent.CATEGORY_BROWSABLE)
        browsableDefaultIntentFilter.addCategory(Intent.CATEGORY_DEFAULT)
        browsableDefaultIntentFilter.addDataScheme("http")
        browsableDefaultIntentFilter.addDataScheme("https")
        manager.addCrossProfileIntentFilter(
            adminComponent,
            browsableDefaultIntentFilter,
            DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
        )

        // Block contacts searching optionally
        val blockContacts: Boolean =
            SettingsManager.instance.blockContactsSearchingEnabled
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.setManagedProfileContactsAccessPolicy(
                PackagePolicy(
                    if (blockContacts) {
                        PackagePolicy.PACKAGE_POLICY_ALLOWLIST
                    } else {
                        PackagePolicy.PACKAGE_POLICY_BLOCKLIST
                    },
                ),
            )
        } else {
            manager.setCrossProfileContactsSearchDisabled(adminComponent, blockContacts)
        }

        val customProfileName = SettingsManager.instance.workProfileName?.trim().orEmpty()
        if (customProfileName.isNotEmpty()) {
            manager.setProfileName(adminComponent, customProfileName)
        }

        applyAdminSupportMessages(context, manager, adminComponent)
        applyImageCaptureProvider(manager, adminComponent)

        manager.setProfileEnabled(adminComponent)
    }

    fun applyAdminSupportMessages(
        context: Context,
        manager: DevicePolicyManager,
        adminComponent: ComponentName,
    ) {
        val shortMsg = context.getString(R.string.admin_support_message_short_default)
        val longMsg = context.getString(R.string.admin_support_message_long_default)
        manager.setShortSupportMessage(adminComponent, shortMsg)
        manager.setLongSupportMessage(adminComponent, longMsg)
    }

    fun applyImageCaptureProvider(
        manager: DevicePolicyManager,
        adminComponent: ComponentName,
    ) {
        val flattened = SettingsManager.instance.imageCaptureProvider?.trim().orEmpty()
        val component = if (flattened.isNotEmpty()) ComponentName.unflattenFromString(flattened) else null
        if (component != null) {
            val filter = IntentFilter(MediaStore.ACTION_IMAGE_CAPTURE)
            filter.addCategory(Intent.CATEGORY_DEFAULT)
            manager.addPersistentPreferredActivity(adminComponent, filter, component)
        }
    }

    /** Hide all launcher and main-profile UI components inside the managed work profile.  */
    fun hideMainActivityInManagedProfile(context: Context) {
        val pm = context.getPackageManager()
        val appContext = context.getApplicationContext()
        val componentsToDisable =
            arrayOf(
                WelcomeModeActivity::class.java.name,
                WorkProfileWidgetProvider::class.java.name,
            )
        for (cls in componentsToDisable) {
            try {
                pm.setComponentEnabledSetting(
                    ComponentName(appContext, cls),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            } catch (ignored: Exception) {
                // Keep disabling remaining components even if one is absent.
            }
        }
    }

    fun enforceUserRestrictions(context: Context) {
        val manager = context.getSystemService<DevicePolicyManager>(DevicePolicyManager::class.java)
        val adminComponent =
            ComponentName(context.getApplicationContext(), WorkAlcoveDeviceAdminReceiver::class.java)
        manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
        manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS)

        manager.addUserRestriction(adminComponent, UserManager.ALLOW_PARENT_PROFILE_APP_LINKING)

        if (SettingsManager.instance.adbSecureEnabled) {
            manager.addUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
        } else {
            manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
        }

        try {
            if (SettingsManager.instance.blockUsbFileTransferEnabled) {
                manager.addUserRestriction(adminComponent, UserManager.DISALLOW_USB_FILE_TRANSFER)
            } else {
                manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_USB_FILE_TRANSFER)
            }
        } catch (_: SecurityException) {
            // BYOD profile owners on Android 11+ may not be permitted to toggle USB file transfer.
        }
    }

    fun getManagedProfileUserHandle(context: Context): UserHandle? {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
        val currentUser = Process.myUserHandle()
        return runCatching {
            launcherApps.profiles.firstOrNull { profile ->
                if (profile == currentUser) return@firstOrNull false
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return@firstOrNull true
                // getLauncherUserInfo returns null unless the caller holds ROLE_HOME; without ACCESS_HIDDEN_PROFILES,
                // launcherApps.profiles already omits Private Space.
                val userType = launcherApps.getLauncherUserInfo(profile)?.userType
                userType == null || userType == UserManager.USER_TYPE_PROFILE_MANAGED
            }
        }.getOrNull()
    }

    fun hasOtherWorkProfile(context: Context): Boolean =
        getManagedProfileUserHandle(context) != null && !isWorkProfileAvailable(context)

    fun isWorkProfilePaused(context: Context): Boolean {
        val users = context.getSystemService(UserManager::class.java) ?: return false
        val workUser = getManagedProfileUserHandle(context) ?: return false
        return runCatching { users.isQuietModeEnabled(workUser) }.getOrDefault(false)
    }

    fun openWorkProfileSettings(context: Context) {
        val candidates =
            listOf(
                Intent(Settings.ACTION_SYNC_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return
            }
        }
    }

    val isMIUI: Boolean
        // Detect if the device is MIUI
        get() {
            try {
                val proc =
                    Runtime.getRuntime().exec("getprop ro.miui.ui.version.name")
                val reader =
                    BufferedReader(InputStreamReader(proc.getInputStream()))
                val line = reader.readLine().trim { it <= ' ' }
                return !line.isEmpty()
            } catch (e: Exception) {
                return false
            }
        }

    // From <https://stackoverflow.com/questions/3035692/how-to-convert-a-drawable-to-a-bitmap>
    fun drawableToBitmap(drawable: Drawable): Bitmap? {
        if (drawable is BitmapDrawable) {
            return drawable.getBitmap()
        }

        var width = drawable.getIntrinsicWidth()
        width = if (width > 0) width else 1
        var height = drawable.getIntrinsicHeight()
        height = if (height > 0) height else 1

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight())
        drawable.draw(canvas)

        return bitmap
    }

    fun killWorkProfileServices(
        serviceMain: IWorkProfileService?,
        serviceWork: IWorkProfileService?,
    ) {
        // Ensure that all our other services are killed at this point
        try {
            serviceWork?.stopWorkProfileService(true)
        } catch (e: Exception) {
            // We are stopping anyway
        }

        try {
            serviceMain?.stopWorkProfileService(false)
        } catch (e: Exception) {
            // We are stopping anyway
        }
    }

    // Delete apps that no longer exist from the auto freeze list
    fun deleteMissingApps(
        pref: String,
        apps: List<ApplicationInfoWrapper>,
    ) {
        val storage = LocalStorageManager.instance
        val packageNames = apps.mapTo(HashSet()) { it.packageName }
        val retainedPackages = storage.getStringList(pref).filter { it in packageNames }
        storage.setStringList(pref, retainedPackages.toTypedArray())
    }

    fun createLauncherShortcut(
        context: Context,
        launchIntent: Intent,
        icon: Icon?,
        id: String?,
        label: String,
    ) {
        val appContext = context.getApplicationContext()
        val shortcutManager =
            appContext.getSystemService<ShortcutManager?>(ShortcutManager::class.java)

        if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported()) {
            val info =
                ShortcutInfo
                    .Builder(appContext, id)
                    .setIntent(launchIntent)
                    .setIcon(icon)
                    .setShortLabel(label)
                    .setLongLabel(label)
                    .build()
            SHORTCUT_EXECUTOR.execute(
                Runnable {
                    val addIntent = shortcutManager.createShortcutResultIntent(info)
                    shortcutManager.requestPinShortcut(
                        info,
                        PendingIntent
                            .getBroadcast(
                                appContext,
                                0,
                                addIntent,
                                PendingIntent.FLAG_IMMUTABLE,
                            ).getIntentSender(),
                    )
                },
            )
        } else {
            Handler(Looper.getMainLooper()).post(
                Runnable {
                    Toast
                        .makeText(
                            appContext,
                            appContext.getString(R.string.unsupported_launcher),
                            Toast.LENGTH_LONG,
                        ).show()
                },
            )
        }
    }

    private const val PREF_SHORTCUT_BASE_LABELS = "shortcut_base_labels"

    fun saveShortcutBaseLabel(
        context: Context,
        shortcutId: String,
        baseLabel: String,
    ) {
        context
            .getSharedPreferences(PREF_SHORTCUT_BASE_LABELS, Context.MODE_PRIVATE)
            .edit()
            .putString(shortcutId, baseLabel)
            .apply()
    }

    fun updatePinnedShortcutLabels(
        context: Context,
        frozenStateByPackage: Map<String, Boolean>,
    ) {
        val appContext = context.applicationContext
        val shortcutManager = appContext.getSystemService(ShortcutManager::class.java) ?: return
        val baseLabelPrefs = appContext.getSharedPreferences(PREF_SHORTCUT_BASE_LABELS, Context.MODE_PRIVATE)
        val prefix = SettingsManager.instance.shortcutPrefix
        val dynamicMode = SettingsManager.instance.dynamicShortcutLabelsEnabled

        SHORTCUT_EXECUTOR.execute {
            val updated = ArrayList<ShortcutInfo>()
            for (existing in shortcutManager.pinnedShortcuts) {
                val id = existing.id
                if (!id.startsWith("WorkAlcove-") || id == "WorkAlcove-freeze-all") continue
                val pkg = existing.intent?.getStringExtra("packageName") ?: continue
                val isFrozen = frozenStateByPackage[pkg] ?: continue
                val baseLabel = baseLabelPrefs.getString(id, null) ?: existing.shortLabel?.toString() ?: pkg
                val formatted = ShortcutLabelFormatter.formatLabel(baseLabel, prefix, dynamicMode, isFrozen)
                if (formatted == existing.shortLabel?.toString()) continue
                val rebuilt =
                    ShortcutInfo
                        .Builder(appContext, id)
                        .setIntent(existing.intent!!)
                        .setShortLabel(formatted)
                        .setLongLabel(formatted)
                        .build()
                updated.add(rebuilt)
            }
            if (updated.isNotEmpty()) {
                runCatching { shortcutManager.updateShortcuts(updated) }
            }
        }
    }

    fun notifyShortcutLabelsChanged(
        context: Context,
        packages: Collection<String>,
        frozen: Boolean,
    ) {
        val list = packages.filter { it.isNotBlank() }.distinct()
        if (list.isEmpty()) return
        runCatching {
            val intent = Intent(DummyActivity.SYNC_SHORTCUT_LABELS)
            transferIntentToProfile(context, intent)
            intent.putExtra("packages", list.toTypedArray())
            intent.putExtra("frozen", frozen)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    // Functions to load scaled down version of Bitmap
    // from <https://developer.android.com/topic/performance/graphics/load-bitmap?hl=es#java>
    fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        // Raw height and width of image
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2

            // Calculate the largest inSampleSize value that is a power of 2 and keeps both
            // height and width larger than the requested height and width.
            while ((halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }

        return inSampleSize
    }

    fun decodeSampledBitmap(
        filePath: String?,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap? {
        // First decode with inJustDecodeBounds=true to check dimensions
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeFile(filePath, options)

        // Calculate inSampleSize
        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)

        // Decode bitmap with inSampleSize set
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(filePath, options)
    }

    fun decodeSampledBitmap(
        fd: FileDescriptor?,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap? {
        // First decode with inJustDecodeBounds=true to check dimensions
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeFileDescriptor(fd, null, options)

        // Calculate inSampleSize
        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight)

        // Decode bitmap with inSampleSize set
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFileDescriptor(fd, null, options)
    }

    // Get file's extension name
    fun getFileExtension(filePath: String): String? {
        val index = filePath.lastIndexOf(".")
        if (index > 0) {
            return filePath.substring(index + 1)
        } else {
            return null
        }
    }

    // Check if USAGE_STATS is granted
    fun checkUsageStatsPermission(context: Context): Boolean = checkSpecialAccessPermission(context, AppOpsManager.OPSTR_GET_USAGE_STATS)

    // Check if SYSTEM_ALERT_WINDOW is granted
    fun checkSystemAlertPermission(context: Context): Boolean =
        checkSpecialAccessPermission(context, AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW)

    // Check if all file access r/w is granted
    @RequiresApi(Build.VERSION_CODES.R)
    fun checkAllFileAccessPermission(): Boolean = Environment.isExternalStorageManager()

    // Check special access permission through AppOps
    fun checkSpecialAccessPermission(
        context: Context,
        name: String,
    ): Boolean {
        val appops = context.getSystemService<AppOpsManager>(AppOpsManager::class.java)
        val mode = appops.checkOpNoThrow(name, Process.myUid(), context.getPackageName())
        return mode == AppOpsManager.MODE_ALLOWED
    }

    // Pipe an InputStream to OutputStream
    @Throws(IOException::class)
    fun pipe(
        `is`: InputStream,
        os: OutputStream,
    ) {
        var n: Int
        val buffer = ByteArray(65536)
        while ((`is`.read(buffer).also { n = it }) > -1) {
            os.write(buffer, 0, n)
        }
    }

    // Utilities to build notifications for cross-version compatibility
    private const val NOTIFICATION_CHANNEL_ID = "WorkAlcoveService"
    private const val NOTIFICATION_CHANNEL_IMPORTANT = "WorkAlcoveService-Important"

    fun buildNotification(
        context: Context,
        ticker: String?,
        title: String?,
        desc: String?,
        icon: Int,
    ): Notification = buildNotification(context, false, ticker, title, desc, icon)

    fun buildNotification(
        context: Context,
        important: Boolean,
        ticker: String?,
        title: String?,
        desc: String?,
        icon: Int,
    ): Notification {
        val id = if (important) NOTIFICATION_CHANNEL_IMPORTANT else NOTIFICATION_CHANNEL_ID
        // Android O and later: Notification Channel
        val nm = context.getSystemService<NotificationManager>(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) == null) {
            val chan =
                NotificationChannel(
                    id,
                    if (important) {
                        context.getString(R.string.notifications_important)
                    } else {
                        context.getString(R.string.app_name)
                    },
                    if (important) {
                        NotificationManager.IMPORTANCE_HIGH
                    } else {
                        NotificationManager.IMPORTANCE_MIN
                    },
                )
            nm.createNotificationChannel(chan)
        }

        // Disable everything: do not disturb the user
        val chan = nm.getNotificationChannel(id)
        if (!important) {
            chan.enableVibration(false)
            chan.enableLights(false)
            chan.setImportance(NotificationManager.IMPORTANCE_MIN)
        } else {
            chan.enableVibration(true)
            chan.setImportance(NotificationManager.IMPORTANCE_HIGH)
        }
        nm.createNotificationChannel(chan)

        // Create foreground notification to keep the service alive
        return Notification
            .Builder(context, id)
            .setTicker(ticker)
            .setContentTitle(title)
            .setContentText(desc)
            .setSmallIcon(icon)
            .build()
    }

    // A wrapper over arbitrary ActivityResultContract that provides
    // hardcoded input parameters and do not accept input with launch()
    class ActivityResultContractInputWrapper<I, O, T : ActivityResultContract<I?, O?>?>(
        private val mInner: T?,
        private val mInput: I?,
    ) : ActivityResultContract<Void?, O?>() {
        override fun createIntent(
            context: Context,
            input: Void?,
        ): Intent = mInner!!.createIntent(context, mInput)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): O? = mInner!!.parseResult(resultCode, intent)
    }
}
