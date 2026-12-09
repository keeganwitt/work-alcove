package com.github.keeganwitt.workalcove.util

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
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

    // Enforce all settings
    fun applyAll() {
        applyCrossProfileFileChooser()
        applyPaymentStub()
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
