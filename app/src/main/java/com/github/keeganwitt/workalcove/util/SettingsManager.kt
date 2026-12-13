package com.github.keeganwitt.workalcove.util

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.appcompat.app.AppCompatDelegate
import com.github.keeganwitt.workalcove.core.ThemeMode
import com.github.keeganwitt.workalcove.services.PaymentStubService
import com.github.keeganwitt.workalcove.ui.DummyActivity

class SettingsManager private constructor(
    private val mContext: Application,
) {
    private val mStorage: LocalStorageManager = LocalStorageManager.instance

    private fun syncSettingsToProfileBool(
        name: String?,
        value: Boolean,
    ) {
        val intent: Intent = Intent(DummyActivity.SYNCHRONIZE_PREFERENCE)
        intent.putExtra("name", name)
        intent.putExtra("boolean", value)
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Utility.transferIntentToProfile(mContext, intent)
        mContext.startActivity(intent)
    }

    private fun syncSettingsToProfileInt(
        name: String?,
        value: Int,
    ) {
        val intent: Intent = Intent(DummyActivity.SYNCHRONIZE_PREFERENCE)
        intent.putExtra("name", name)
        intent.putExtra("int", value)
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Utility.transferIntentToProfile(mContext, intent)
        mContext.startActivity(intent)
    }

    private fun syncSettingsToProfileString(
        name: String?,
        value: String?,
    ) {
        val intent: Intent = Intent(DummyActivity.SYNCHRONIZE_PREFERENCE)
        intent.putExtra("name", name)
        intent.putExtra("string", value.orEmpty())
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Utility.transferIntentToProfile(mContext, intent)
        mContext.startActivity(intent)
    }

    // Enforce all settings
    fun applyAll() {
        applyThemeMode()
        applyCrossProfileFileChooser()
        applyPaymentStub()
    }

    fun applyThemeMode() {
        val nightMode =
            when (themeMode) {
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    // Read and apply the enabled state of the cross profile file chooser
    fun applyCrossProfileFileChooser() {
        val enabled =
            mStorage.getBoolean(LocalStorageManager.PREF_CROSS_PROFILE_FILE_CHOOSER)
        mContext.getPackageManager().setComponentEnabledSetting(
            ComponentName(mContext, CrossProfileDocumentsProvider::class.java),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    var crossProfileFileChooserEnabled: Boolean
        // Get the enabled state of the cross profile file chooser
        get() = mStorage.getBoolean(LocalStorageManager.PREF_CROSS_PROFILE_FILE_CHOOSER)
        // Set the enabled state of the cross profile file chooser
        set(enabled) {
            mStorage.setBoolean(
                LocalStorageManager.PREF_CROSS_PROFILE_FILE_CHOOSER,
                enabled,
            )
            applyCrossProfileFileChooser()
            syncSettingsToProfileBool(
                LocalStorageManager.PREF_CROSS_PROFILE_FILE_CHOOSER,
                enabled,
            )
        }

    var crossProfilePickerEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_CROSS_PROFILE_PICKER)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_CROSS_PROFILE_PICKER, enabled)
            syncSettingsToProfileBool(
                LocalStorageManager.PREF_CROSS_PROFILE_PICKER,
                enabled,
            )
        }

    var blockContactsSearchingEnabled: Boolean
        // Get the blocked state of cross-profile contacts searching
        get() = mStorage.getBoolean(LocalStorageManager.PREF_BLOCK_CONTACTS_SEARCHING)
        // Set the blocked state of cross-profile contacts searching
        set(enabled) {
            mStorage.setBoolean(
                LocalStorageManager.PREF_BLOCK_CONTACTS_SEARCHING,
                enabled,
            )
            syncSettingsToProfileBool(
                LocalStorageManager.PREF_BLOCK_CONTACTS_SEARCHING,
                enabled,
            )
        }

    var autoFreezeServiceEnabled: Boolean
        // Get the enabled state of the auto freeze service
        get() = mStorage.getBoolean(LocalStorageManager.PREF_AUTO_FREEZE_SERVICE)
        // Set the enabled state of the auto freeze service
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_AUTO_FREEZE_SERVICE, enabled)
        }

    var autoFreezeDelay: Int
        // Get the delay for auto freeze service
        get() {
            var ret = mStorage.getInt(LocalStorageManager.PREF_AUTO_FREEZE_DELAY)
            if (ret == Int.MIN_VALUE) {
                // Default delay is 0 seconds
                ret = 0
            }
            return ret
        }
        // Set the delay for auto freeze service (in seconds)
        set(seconds) {
            mStorage.setInt(LocalStorageManager.PREF_AUTO_FREEZE_DELAY, seconds)
            syncSettingsToProfileInt(LocalStorageManager.PREF_AUTO_FREEZE_DELAY, seconds)
        }

    var skipForegroundEnabled: Boolean
        // Get the enabled state of "skip foreground"
        get() = mStorage.getBoolean(LocalStorageManager.PREF_DONT_FREEZE_FOREGROUND)
        // Set the enabled state of "skip foreground"
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_DONT_FREEZE_FOREGROUND, enabled)
            syncSettingsToProfileBool(
                LocalStorageManager.PREF_DONT_FREEZE_FOREGROUND,
                enabled,
            )
        }

    var paymentStubEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_PAYMENT_STUB)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_PAYMENT_STUB, enabled)
            applyPaymentStub()
        }

    var workProfileName: String?
        get() = mStorage.getString(LocalStorageManager.PREF_WORK_PROFILE_NAME)
        set(name) {
            mStorage.setString(LocalStorageManager.PREF_WORK_PROFILE_NAME, name)
            syncSettingsToProfileString(LocalStorageManager.PREF_WORK_PROFILE_NAME, name)
        }

    var adbSecureEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_ADB_SECURE)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_ADB_SECURE, enabled)
            syncSettingsToProfileBool(LocalStorageManager.PREF_ADB_SECURE, enabled)
        }

    var blockUsbFileTransferEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_BLOCK_USB_FILE_TRANSFER)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_BLOCK_USB_FILE_TRANSFER, enabled)
            syncSettingsToProfileBool(LocalStorageManager.PREF_BLOCK_USB_FILE_TRANSFER, enabled)
        }

    var securityConfirmationEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_SECURITY_CONFIRMATION)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_SECURITY_CONFIRMATION, enabled)
        }

    var imageCaptureProvider: String?
        get() = mStorage.getString(LocalStorageManager.PREF_IMAGE_CAPTURE_PROVIDER)
        set(component) {
            mStorage.setString(LocalStorageManager.PREF_IMAGE_CAPTURE_PROVIDER, component)
            syncSettingsToProfileString(LocalStorageManager.PREF_IMAGE_CAPTURE_PROVIDER, component)
        }

    var appWatcherEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_APP_WATCHER_ENABLED)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_APP_WATCHER_ENABLED, enabled)
            syncSettingsToProfileBool(LocalStorageManager.PREF_APP_WATCHER_ENABLED, enabled)
        }

    var profileWatcherEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_PROFILE_WATCHER_ENABLED)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_PROFILE_WATCHER_ENABLED, enabled)
        }

    var shortcutPrefix: String
        get() = mStorage.getString(LocalStorageManager.PREF_SHORTCUT_PREFIX).orEmpty()
        set(prefix) {
            mStorage.setString(LocalStorageManager.PREF_SHORTCUT_PREFIX, prefix)
        }

    var dynamicShortcutLabelsEnabled: Boolean
        get() = mStorage.getBoolean(LocalStorageManager.PREF_DYNAMIC_SHORTCUT_LABELS)
        set(enabled) {
            mStorage.setBoolean(LocalStorageManager.PREF_DYNAMIC_SHORTCUT_LABELS, enabled)
        }

    var themeMode: String
        get() = ThemeMode.normalize(mStorage.getString(LocalStorageManager.PREF_THEME_MODE))
        set(mode) {
            val normalized = ThemeMode.normalize(mode)
            mStorage.setString(LocalStorageManager.PREF_THEME_MODE, normalized)
            applyThemeMode()
            syncSettingsToProfileString(LocalStorageManager.PREF_THEME_MODE, normalized)
        }

    // Enable / disable the payment stub component based on settings in local storage
    fun applyPaymentStub() {
        val enabled = mStorage.getBoolean(LocalStorageManager.PREF_PAYMENT_STUB)
        mContext.getPackageManager().setComponentEnabledSetting(
            ComponentName(mContext, PaymentStubService::class.java),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    companion object {
        lateinit var instance: SettingsManager
            private set

        fun initialize(application: Application) {
            instance = SettingsManager(application)
        }
    }
}
