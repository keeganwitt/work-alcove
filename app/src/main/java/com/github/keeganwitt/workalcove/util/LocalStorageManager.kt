package com.github.keeganwitt.workalcove.util

import android.content.Context
import android.content.SharedPreferences
import java.util.regex.Pattern

class LocalStorageManager private constructor(
    context: Context,
) {
    private val mPrefs: SharedPreferences = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    // === Wrapper methods from SharedPreferences ===
    fun remove(pref: String?) {
        mPrefs.edit().remove(pref).apply()
    }

    fun getBoolean(pref: String?): Boolean = mPrefs.getBoolean(pref, false)

    fun setBoolean(
        pref: String?,
        value: Boolean,
    ) {
        mPrefs.edit().putBoolean(pref, value).apply()
    }

    fun getInt(pref: String?): Int = mPrefs.getInt(pref, Int.MIN_VALUE)

    fun setInt(
        pref: String?,
        value: Int,
    ) {
        mPrefs.edit().putInt(pref, value).apply()
    }

    fun getString(pref: String?): String? = mPrefs.getString(pref, null)

    fun setString(
        pref: String?,
        value: String?,
    ) {
        mPrefs.edit().putString(pref, value).apply()
    }

    fun getStringList(pref: String?): Array<String> = listDividerPattern.split(mPrefs.getString(pref, "").orEmpty())

    fun setStringList(
        pref: String?,
        list: Array<String>,
    ) {
        mPrefs.edit().putString(pref, list.joinToString(LIST_DIVIDER)).apply()
    }

    fun stringListContains(
        pref: String?,
        item: String?,
    ): Boolean = item in getStringList(pref)

    fun appendStringList(
        pref: String?,
        newItem: String?,
    ) {
        var str = mPrefs.getString(pref, null)
        if (str == null) {
            str = newItem
        } else {
            str += LIST_DIVIDER + newItem
        }
        mPrefs.edit().putString(pref, str).apply()
    }

    fun removeFromStringList(
        pref: String?,
        item: String,
    ) {
        setStringList(pref, getStringList(pref).filterNot { it == item }.toTypedArray())
    }

    companion object {
        const val PREF_IS_SETTING_UP: String = "is_setting_up"
        const val PREF_HAS_SETUP: String = "has_setup"
        const val PREF_AUTO_FREEZE_LIST_WORK_PROFILE: String = "auto_freeze_list_work_profile"
        const val PREF_CROSS_PROFILE_FILE_CHOOSER: String = "cross_profile_file_chooser"
        const val PREF_CROSS_PROFILE_PICKER: String = "cross_profile_picker"
        const val PREF_AUTH_KEY: String = "auth_key"
        const val PREF_AUTH_NONCES: String = "auth_nonces"
        const val PREF_AUTO_FREEZE_SERVICE: String = "auto_freeze_service"
        const val PREF_DONT_FREEZE_FOREGROUND: String = "dont_freeze_foreground"
        const val PREF_AUTO_FREEZE_DELAY: String = "auto_freeze_delay"
        const val PREF_BLOCK_CONTACTS_SEARCHING: String = "block_contacts_searching"
        const val PREF_PAYMENT_STUB: String = "payment_stub"
        const val PREF_WORK_PROFILE_NAME: String = "work_profile_name"
        const val PREF_ADB_SECURE: String = "adb_secure"
        const val PREF_BLOCK_USB_FILE_TRANSFER: String = "block_usb_file_transfer"
        const val PREF_SECURITY_CONFIRMATION: String = "security_confirmation"
        const val PREF_ADMIN_SUPPORT_MESSAGE_ENABLED: String = "admin_support_message_enabled"
        const val PREF_ADMIN_SHORT_SUPPORT_MESSAGE: String = "admin_short_support_message"
        const val PREF_IMAGE_CAPTURE_PROVIDER: String = "image_capture_provider"
        const val PREF_APP_WATCHER_ENABLED: String = "app_watcher_enabled"
        const val PREF_PROFILE_WATCHER_ENABLED: String = "profile_watcher_enabled"
        const val PREF_SHORTCUT_PREFIX: String = "shortcut_prefix"
        const val PREF_DYNAMIC_SHORTCUT_LABELS: String = "dynamic_shortcut_labels"

        private const val LIST_DIVIDER = ","
        private val listDividerPattern = Pattern.compile(LIST_DIVIDER)

        private var sInstance: LocalStorageManager? = null

        // Should be called in Application class
        fun initialize(context: Context) {
            sInstance = LocalStorageManager(context)
        }

        val instance: LocalStorageManager
            get() {
                checkNotNull(sInstance) { "LocalStorageManager must be initialized at start-up" }
                return sInstance!!
            }
    }
}
