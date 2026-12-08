package com.arcturus.haven.ui

import android.app.ActivityManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.provider.Settings
import android.view.View
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.CheckBoxPreference
import androidx.preference.DropDownPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.arcturus.haven.R
import com.arcturus.haven.core.HavenExperienceMode
import com.arcturus.haven.core.HavenModePreferences.getMode
import com.arcturus.haven.services.IHavenService
import com.arcturus.haven.util.SettingsManager
import com.arcturus.haven.util.Utility
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsFragment : PreferenceFragmentCompat(), Preference.OnPreferenceChangeListener {
    private val mManager: SettingsManager = SettingsManager.instance
    private var mServiceWork: IHavenService? = null

    private var mPrefCrossProfileFileChooser: CheckBoxPreference? = null
    private var mPrefCrossProfilePicker: CheckBoxPreference? = null
    private var mPrefBlockContactsSearching: CheckBoxPreference? = null
    private var mPrefAutoFreezeService: CheckBoxPreference? = null
    private var mPrefSkipForeground: CheckBoxPreference? = null
    private var mPrefPaymentStub: CheckBoxPreference? = null

    private var mPrefAutoFreezeDelay: DropDownPreference? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(
            view.findViewById<View?>(androidx.preference.R.id.recycler_view)!!,
            OnApplyWindowInsetsListener { v: View?, windowInsets: WindowInsetsCompat? ->
                val insets = windowInsets!!.getInsets(WindowInsetsCompat.Type.systemBars())
                v!!.setPaddingRelative(0, 0, 0, insets.bottom)
                WindowInsetsCompat.CONSUMED
            })
    }

    override fun onCreatePreferences(bundle: Bundle?, s: String?) {
        addPreferencesFromResource(R.xml.preferences_settings)
        mServiceWork = IHavenService.Stub.asInterface(
            requireActivity().intent.getBundleExtra("extras")!!.getBinder("profile_service")
        )

        // Set experience mode switcher
        val modePref = findPreference<Preference>(SETTINGS_EXPERIENCE_MODE)
        if (modePref != null) {
            modePref.setSummary(modeLabel(getMode(requireContext())))
            modePref.setOnPreferenceClickListener(Preference.OnPreferenceClickListener { pref: Preference? ->
                val modeIntent = Intent(requireContext(), WelcomeModeActivity::class.java)
                modeIntent.putExtra(WelcomeModeActivity.EXTRA_RECONFIGURE, true)
                startActivity(modeIntent)
                true
            })
        }

        // Set the displayed version
        try {
            findPreference<Preference>(SETTINGS_VERSION)?.setSummary(
                this.packageInfo.versionName
            )
        } catch (e: PackageManager.NameNotFoundException) {
            // WTF?
        }

        findPreference<Preference>(SETTINGS_SOURCE_CODE)!!
            .setOnPreferenceClickListener(Preference.OnPreferenceClickListener { pref: Preference? ->
                this.openSummaryUrl(
                    pref!!
                )
            })
        findPreference<Preference>(SETTINGS_BUG_REPORT)!!
            .setOnPreferenceClickListener(Preference.OnPreferenceClickListener { pref: Preference? ->
                this.openSummaryUrl(
                    pref!!
                )
            })
        findPreference<Preference>(SETTINGS_PATREON)!!
            .setOnPreferenceClickListener(Preference.OnPreferenceClickListener { pref: Preference? ->
                this.openSummaryUrl(
                    pref!!
                )
            })
        findPreference<Preference>(SETTINGS_TRANSLATE)!!
            .setOnPreferenceClickListener(Preference.OnPreferenceClickListener { pref: Preference? ->
                this.openSummaryUrl(
                    pref!!
                )
            })

        // === Interactions ===
        mPrefCrossProfileFileChooser =
            findPreference<CheckBoxPreference>(SETTINGS_CROSS_PROFILE_FILE_CHOOSER)
        mPrefCrossProfileFileChooser!!.setChecked(mManager.crossProfileFileChooserEnabled)
        mPrefCrossProfileFileChooser!!.setOnPreferenceChangeListener(this)
        mPrefCrossProfilePicker =
            findPreference<CheckBoxPreference>(SETTINGS_CROSS_PROFILE_PICKER)
        mPrefCrossProfilePicker!!.setChecked(mManager.crossProfilePickerEnabled)
        mPrefCrossProfilePicker!!.setOnPreferenceChangeListener(this)
        mPrefBlockContactsSearching =
            findPreference<CheckBoxPreference>(SETTINGS_BLOCK_CONTACTS_SEARCHING)
        mPrefBlockContactsSearching!!.setChecked(mManager.blockContactsSearchingEnabled)
        mPrefBlockContactsSearching!!.setOnPreferenceChangeListener(this)
        mPrefPaymentStub =
            findPreference<CheckBoxPreference>(SETTINGS_PAYMENT_STUB)
        mPrefPaymentStub!!.setChecked(mManager.paymentStubEnabled)
        mPrefPaymentStub!!.setOnPreferenceChangeListener(this)

        // === Services ===
        mPrefAutoFreezeService =
            findPreference<CheckBoxPreference>(SETTINGS_AUTO_FREEZE_SERVICE)
        mPrefAutoFreezeService!!.setChecked(mManager.autoFreezeServiceEnabled)
        mPrefAutoFreezeService!!.setOnPreferenceChangeListener(this)
        mPrefAutoFreezeDelay = findPreference<DropDownPreference>(SETTINGS_AUTO_FREEZE_DELAY)
        mPrefAutoFreezeDelay!!.setOnPreferenceChangeListener(this)
        mPrefAutoFreezeDelay!!.entries = AUTO_FREEZE_DELAY_SECONDS
            .map { getString(R.string.format_minutes, it / 60) }.toTypedArray()
        mPrefAutoFreezeDelay!!.entryValues = AUTO_FREEZE_DELAY_SECONDS
            .map { it.toString() }.toTypedArray()
        updateAutoFreezeDelay()
        mPrefSkipForeground =
            findPreference<CheckBoxPreference>(SETTINGS_SKIP_FOREGROUND)
        mPrefSkipForeground!!.setChecked(mManager.skipForegroundEnabled)
        mPrefSkipForeground!!.setOnPreferenceChangeListener(this)

        // Disable FileSuttle on Q for now
        // Supported on R and beyond
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            mPrefCrossProfileFileChooser!!.setEnabled(false)
        }

        // Disable FileShuttle for Android Go
        // as it requires SYSTEM_ALERT_WINDOW which
        // is not allowed on Go devices
        val am = requireContext().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (am.isLowRamDevice()) {
            mPrefCrossProfileFileChooser!!.setEnabled(false)
        }
    }

    @get:Throws(PackageManager.NameNotFoundException::class)
    @get:Suppress("deprecation")
    private val packageInfo: PackageInfo
        get() {
            val packageManager = requireContext().getPackageManager()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return packageManager.getPackageInfo(
                    requireContext().getPackageName(),
                    PackageManager.PackageInfoFlags.of(0)
                )
            }
            return packageManager.getPackageInfo(requireContext().getPackageName(), 0)
        }

    override fun onResume() {
        super.onResume()

        // Update all preferences that may change when returning
        // i.e. preferences that open another dialog for picking
        updateAutoFreezeDelay()
        val modePref = findPreference<Preference>(SETTINGS_EXPERIENCE_MODE)
        if (modePref != null) {
            modePref.setSummary(modeLabel(getMode(requireContext())))
        }
    }

    private fun modeLabel(mode: HavenExperienceMode?): Int {
        if (mode == HavenExperienceMode.LAUNCHER_ONLY) return R.string.welcome_mode_launcher_title
        if (mode == HavenExperienceMode.ISOLATION_ONLY) return R.string.welcome_mode_isolation_title
        return R.string.welcome_mode_both_title
    }

    private fun updateAutoFreezeDelay() {
        mPrefAutoFreezeDelay!!.setSummary(
            getString(
                R.string.format_minutes,
                mManager.autoFreezeDelay / 60
            )
        )
    }

    private fun openSummaryUrl(pref: Preference): Boolean {
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setData(Uri.parse(pref.getSummary().toString()))
        startActivity(intent)
        return true
    }

    override fun onPreferenceChange(preference: Preference, newState: Any?): Boolean {
        if (preference === mPrefCrossProfileFileChooser) {
            val enabled = newState as Boolean
            if (!enabled) {
                mManager.crossProfileFileChooserEnabled = false
                return true
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Request all files permission on R and beyond
                var hasPermission = ensureSpecialAccessPermission(
                    CheckPermissionCallback {
                        try {
                            return@CheckPermissionCallback mServiceWork!!.hasAllFileAccessPermission() && Utility.checkAllFileAccessPermission()
                        } catch (e: RemoteException) {
                            return@CheckPermissionCallback false
                        }
                    },
                    R.string.request_storage_manager,
                    Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                )

                if (!hasPermission) {
                    return false
                }

                // Also needs system alert window permission
                // because File Shuttle needs to start activities in the background
                // We cannot do the same notification trick as in initial setup
                // because it would be too annoying having to click a notification
                // every time a user tries to use File Shuttle.
                // NOTE: Enabling this permission may mask some bugs with background
                // activities. Always test with this disabled.
                hasPermission = ensureSpecialAccessPermission(CheckPermissionCallback {
                    try {
                        return@CheckPermissionCallback mServiceWork!!.hasSystemAlertPermission() && Utility.checkSystemAlertPermission(
                            requireContext()
                        )
                    } catch (e: RemoteException) {
                        return@CheckPermissionCallback false
                    }
                }, R.string.request_system_alert, Settings.ACTION_MANAGE_OVERLAY_PERMISSION)

                if (!hasPermission) {
                    return false
                }
            }

            mManager.crossProfileFileChooserEnabled = true
            return true
        } else if (preference === mPrefCrossProfilePicker) {
            mManager.crossProfilePickerEnabled = newState as Boolean
            return true
        } else if (preference === mPrefBlockContactsSearching) {
            mManager.blockContactsSearchingEnabled = newState as Boolean
            return true
        } else if (preference === mPrefAutoFreezeService) {
            mManager.autoFreezeServiceEnabled = newState as Boolean
            return true
        } else if (preference === mPrefAutoFreezeDelay) {
            mManager.autoFreezeDelay = (newState as String?)!!.toInt()
            updateAutoFreezeDelay()
            return true
        } else if (preference === mPrefSkipForeground) {
            val enabled = newState as Boolean
            if (!enabled) {
                mManager.skipForegroundEnabled = false
                return true
            }

            val hasPermission = ensureSpecialAccessPermission(CheckPermissionCallback {
                try {
                    return@CheckPermissionCallback mServiceWork!!.hasUsageStatsPermission() && Utility.checkUsageStatsPermission(
                        requireContext()
                    )
                } catch (e: RemoteException) {
                    return@CheckPermissionCallback false
                }
            }, R.string.request_usage_stats, Settings.ACTION_USAGE_ACCESS_SETTINGS)

            if (!hasPermission) return false

            mManager.skipForegroundEnabled = true
            return true
        } else if (preference === mPrefPaymentStub) {
            mManager.paymentStubEnabled = newState as Boolean
            return true
        } else {
            return false
        }
    }

    private fun interface CheckPermissionCallback {
        fun check(): Boolean
    }

    private fun ensureSpecialAccessPermission(
        checkPermission: CheckPermissionCallback,
        alertRes: Int,
        settingsAction: String?
    ): Boolean {
        if (!checkPermission.check()) {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(alertRes)
                .setPositiveButton(
                    android.R.string.ok,
                    DialogInterface.OnClickListener { dialog: DialogInterface?, which: Int ->
                        startActivity(
                            Intent(settingsAction)
                        )
                    })
                .setNegativeButton(
                    android.R.string.cancel,
                    DialogInterface.OnClickListener { dialog: DialogInterface?, which: Int -> dialog!!.dismiss() })
                .show()
            return false
        } else {
            return true
        }
    }

    companion object {
        private const val SETTINGS_EXPERIENCE_MODE = "settings_experience_mode"
        private const val SETTINGS_VERSION = "settings_version"
        private const val SETTINGS_SOURCE_CODE = "settings_source_code"
        private const val SETTINGS_TRANSLATE = "settings_translate"
        private const val SETTINGS_BUG_REPORT = "settings_bug_report"
        private const val SETTINGS_PATREON = "settings_patreon"
        private const val SETTINGS_CROSS_PROFILE_FILE_CHOOSER =
            "settings_cross_profile_file_chooser"
        private const val SETTINGS_CROSS_PROFILE_PICKER = "settings_cross_profile_picker"
        private const val SETTINGS_BLOCK_CONTACTS_SEARCHING = "settings_block_contacts_searching"
        private const val SETTINGS_AUTO_FREEZE_SERVICE = "settings_auto_freeze_service"
        private const val SETTINGS_AUTO_FREEZE_DELAY = "settings_auto_freeze_delay"
        private const val SETTINGS_SKIP_FOREGROUND = "settings_dont_freeze_foreground"
        private const val SETTINGS_PAYMENT_STUB = "settings_payment_stub"

        private val AUTO_FREEZE_DELAY_SECONDS = intArrayOf(0, 60, 2 * 60, 5 * 60)
    }
}
