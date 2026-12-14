package com.github.keeganwitt.workalcove.ui

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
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
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.OnApplyWindowInsetsListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.CheckBoxPreference
import androidx.preference.DropDownPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.SettingsBackup
import com.github.keeganwitt.workalcove.core.SettingsSnapshot
import com.github.keeganwitt.workalcove.core.ThemeMode
import com.github.keeganwitt.workalcove.services.IGetAppsCallback
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.services.ProfileWatcherNotification
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility

class SettingsFragment :
    PreferenceFragmentCompat(),
    Preference.OnPreferenceChangeListener {
    private val mManager: SettingsManager = SettingsManager.instance
    private var mServiceWork: IWorkProfileService? = null

    private var mPendingSecurityAction: (() -> Unit)? = null
    private val mSecurityConfirmLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val action = mPendingSecurityAction
            mPendingSecurityAction = null
            if (result.resultCode == Activity.RESULT_OK) {
                action?.invoke()
            } else {
                Toast.makeText(requireContext(), R.string.security_confirmation_failed, Toast.LENGTH_SHORT).show()
            }
        }
    private val mExportSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportSettingsToUri(uri)
        }
    private val mImportSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importSettingsFromUri(uri)
        }

    private var mPrefPermInstallUnknown: Preference? = null
    private var mPrefPermNotifications: Preference? = null
    private var mPrefPermHyperos: Preference? = null

    private var mPrefCrossProfileFileChooser: CheckBoxPreference? = null
    private var mPrefCrossProfilePicker: CheckBoxPreference? = null
    private var mPrefBlockContactsSearching: CheckBoxPreference? = null
    private var mPrefConnectedApps: Preference? = null
    private var mPrefCrossProfileWidgets: Preference? = null
    private var mPrefAutoFreezeService: CheckBoxPreference? = null
    private var mPrefSkipForeground: CheckBoxPreference? = null
    private var mPrefPaymentStub: CheckBoxPreference? = null
    private var mPrefImageCaptureProvider: Preference? = null
    private var mPrefShortcutPrefix: Preference? = null
    private var mPrefDynamicShortcutLabels: CheckBoxPreference? = null

    private var mPrefAdbSecure: CheckBoxPreference? = null
    private var mPrefBlockUsb: CheckBoxPreference? = null
    private var mPrefSecurityConfirm: CheckBoxPreference? = null

    private var mPrefAppWatcher: CheckBoxPreference? = null
    private var mPrefProfileWatcher: CheckBoxPreference? = null
    private var mPrefRenameProfile: Preference? = null

    private var mPrefAutoFreezeDelay: DropDownPreference? = null
    private var mPrefThemeMode: DropDownPreference? = null

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(
            view.findViewById<View?>(androidx.preference.R.id.recycler_view)!!,
            OnApplyWindowInsetsListener { v: View?, windowInsets: WindowInsetsCompat? ->
                val insets = windowInsets!!.getInsets(WindowInsetsCompat.Type.systemBars())
                v!!.setPaddingRelative(0, 0, 0, insets.bottom)
                WindowInsetsCompat.CONSUMED
            },
        )
    }

    override fun onCreatePreferences(
        bundle: Bundle?,
        s: String?,
    ) {
        addPreferencesFromResource(R.xml.preferences_settings)
        mServiceWork =
            IWorkProfileService.Stub.asInterface(
                requireActivity().intent.getBundleExtra("extras")!!.getBinder("profile_service"),
            )

        bindNecessaryPermissions()
        bindAppearance()
        bindInteractions()
        bindSecurityAndPrivacy()
        bindServices()
        bindProfileLifecycle()
        bindAbout()
    }

    private fun bindNecessaryPermissions() {
        mPrefPermInstallUnknown = findPreference(SETTINGS_PERM_INSTALL_UNKNOWN)
        mPrefPermInstallUnknown?.setOnPreferenceClickListener {
            openInstallUnknownAppsSettings()
            true
        }
        mPrefPermNotifications = findPreference(SETTINGS_PERM_NOTIFICATIONS)
        mPrefPermNotifications?.setOnPreferenceClickListener {
            openNotificationSettings()
            true
        }
        mPrefPermHyperos = findPreference(SETTINGS_PERM_HYPEROS)
        mPrefPermHyperos?.isVisible = Utility.isMIUI
        mPrefPermHyperos?.setOnPreferenceClickListener {
            openHyperOsAppPermissions()
            true
        }
        refreshNecessaryPermissionsStatus()
    }

    private fun bindAppearance() {
        mPrefThemeMode = findPreference(SETTINGS_THEME_MODE)
        mPrefThemeMode?.apply {
            entries =
                arrayOf(
                    getString(R.string.settings_theme_mode_system),
                    getString(R.string.settings_theme_mode_light),
                    getString(R.string.settings_theme_mode_dark),
                )
            entryValues = arrayOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
            onPreferenceChangeListener = this@SettingsFragment
        }
        updateThemeMode()
    }

    private fun bindInteractions() {
        mPrefCrossProfileFileChooser = findPreference(SETTINGS_CROSS_PROFILE_FILE_CHOOSER)
        mPrefCrossProfileFileChooser!!.setChecked(mManager.crossProfileFileChooserEnabled)
        mPrefCrossProfileFileChooser!!.setOnPreferenceChangeListener(this)

        mPrefCrossProfilePicker = findPreference(SETTINGS_CROSS_PROFILE_PICKER)
        mPrefCrossProfilePicker!!.setChecked(mManager.crossProfilePickerEnabled)
        mPrefCrossProfilePicker!!.setOnPreferenceChangeListener(this)

        mPrefBlockContactsSearching = findPreference(SETTINGS_BLOCK_CONTACTS_SEARCHING)
        mPrefBlockContactsSearching!!.setChecked(mManager.blockContactsSearchingEnabled)
        mPrefBlockContactsSearching!!.setOnPreferenceChangeListener(this)

        mPrefConnectedApps = findPreference(SETTINGS_CONNECTED_APPS)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            mPrefConnectedApps?.isVisible = false
        } else {
            updateConnectedAppsSummary()
            mPrefConnectedApps?.setOnPreferenceClickListener {
                showConnectedAppsDialog()
                true
            }
        }

        mPrefCrossProfileWidgets = findPreference(SETTINGS_CROSS_PROFILE_WIDGETS)
        updateCrossProfileWidgetsSummary()
        mPrefCrossProfileWidgets?.setOnPreferenceClickListener {
            showCrossProfileWidgetsDialog()
            true
        }

        mPrefPaymentStub = findPreference(SETTINGS_PAYMENT_STUB)
        mPrefPaymentStub!!.setChecked(mManager.paymentStubEnabled)
        mPrefPaymentStub!!.setOnPreferenceChangeListener(this)

        mPrefImageCaptureProvider = findPreference(SETTINGS_IMAGE_CAPTURE_PROVIDER)
        updateImageCaptureSummary()
        mPrefImageCaptureProvider?.setOnPreferenceClickListener {
            showImageCapturePicker()
            true
        }

        mPrefShortcutPrefix = findPreference(SETTINGS_SHORTCUT_PREFIX)
        updateShortcutPrefixSummary()
        mPrefShortcutPrefix?.setOnPreferenceClickListener {
            showShortcutPrefixDialog()
            true
        }

        mPrefDynamicShortcutLabels = findPreference(SETTINGS_DYNAMIC_SHORTCUT_LABELS)
        mPrefDynamicShortcutLabels!!.isChecked = mManager.dynamicShortcutLabelsEnabled
        mPrefDynamicShortcutLabels!!.onPreferenceChangeListener = this

        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            mPrefCrossProfileFileChooser!!.setEnabled(false)
        }
        val am = requireContext().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (am.isLowRamDevice()) {
            mPrefCrossProfileFileChooser!!.setEnabled(false)
        }
    }

    private fun bindSecurityAndPrivacy() {
        findPreference<Preference>(SETTINGS_PERMISSION_SUPERVISION)?.setOnPreferenceClickListener {
            mServiceWork?.let { PermissionSupervisionDialog.showCategoryPicker(requireContext(), it) }
            true
        }

        mPrefAdbSecure = findPreference(SETTINGS_ADB_SECURE)
        mPrefAdbSecure!!.isChecked = mManager.adbSecureEnabled
        mPrefAdbSecure!!.onPreferenceChangeListener = this

        mPrefBlockUsb = findPreference(SETTINGS_BLOCK_USB_FILE_TRANSFER)
        mPrefBlockUsb!!.isChecked = mManager.blockUsbFileTransferEnabled
        mPrefBlockUsb!!.onPreferenceChangeListener = this
        val usbSupported = runCatching { mServiceWork?.isUsbFileTransferRestrictionSupported() == true }.getOrDefault(false)
        if (!usbSupported) {
            mPrefBlockUsb!!.isEnabled = false
            mPrefBlockUsb!!.summary = getString(R.string.settings_block_usb_file_transfer_unsupported)
        }

        mPrefSecurityConfirm = findPreference(SETTINGS_SECURITY_CONFIRMATION)
        mPrefSecurityConfirm!!.isChecked = mManager.securityConfirmationEnabled
        mPrefSecurityConfirm!!.onPreferenceChangeListener = this
    }

    private fun bindServices() {
        mPrefAutoFreezeService = findPreference(SETTINGS_AUTO_FREEZE_SERVICE)
        mPrefAutoFreezeService!!.setChecked(mManager.autoFreezeServiceEnabled)
        mPrefAutoFreezeService!!.setOnPreferenceChangeListener(this)

        mPrefAutoFreezeDelay = findPreference(SETTINGS_AUTO_FREEZE_DELAY)
        mPrefAutoFreezeDelay!!.setOnPreferenceChangeListener(this)
        mPrefAutoFreezeDelay!!.entries =
            AUTO_FREEZE_DELAY_SECONDS
                .map { getString(R.string.format_minutes, it / 60) }
                .toTypedArray()
        mPrefAutoFreezeDelay!!.entryValues =
            AUTO_FREEZE_DELAY_SECONDS
                .map { it.toString() }
                .toTypedArray()
        updateAutoFreezeDelay()

        mPrefSkipForeground = findPreference(SETTINGS_SKIP_FOREGROUND)
        mPrefSkipForeground!!.setChecked(mManager.skipForegroundEnabled)
        mPrefSkipForeground!!.setOnPreferenceChangeListener(this)

        mPrefAppWatcher = findPreference(SETTINGS_APP_WATCHER)
        mPrefAppWatcher!!.isChecked = mManager.appWatcherEnabled
        mPrefAppWatcher!!.onPreferenceChangeListener = this

        mPrefProfileWatcher = findPreference(SETTINGS_PROFILE_WATCHER)
        mPrefProfileWatcher!!.isChecked = mManager.profileWatcherEnabled
        mPrefProfileWatcher!!.onPreferenceChangeListener = this
    }

    private fun bindProfileLifecycle() {
        findPreference<Preference>(SETTINGS_EXPORT_BACKUP)?.setOnPreferenceClickListener {
            mExportSettingsLauncher.launch("work-alcove-settings.json")
            true
        }

        findPreference<Preference>(SETTINGS_IMPORT_BACKUP)?.setOnPreferenceClickListener {
            mImportSettingsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            true
        }

        mPrefRenameProfile = findPreference(SETTINGS_RENAME_WORK_PROFILE)
        updateProfileNameSummary()
        mPrefRenameProfile?.setOnPreferenceClickListener {
            showRenameProfileDialog()
            true
        }

        findPreference<Preference>(SETTINGS_REPAIR_WORK_PROFILE)?.setOnPreferenceClickListener {
            runCatching { mServiceWork?.repairWorkProfile() }
                .onSuccess {
                    Toast.makeText(requireContext(), R.string.repair_work_profile_success, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(requireContext(), R.string.repair_work_profile_failed, Toast.LENGTH_SHORT).show()
                }
            true
        }

        findPreference<Preference>(SETTINGS_DESTROY_WORK_PROFILE)?.setOnPreferenceClickListener {
            showDestroyProfileConfirmation()
            true
        }
    }

    private fun bindAbout() {
        try {
            findPreference<Preference>(SETTINGS_VERSION)?.setSummary(this.packageInfo.versionName)
        } catch (_: PackageManager.NameNotFoundException) {
        }
        findPreference<Preference>(SETTINGS_SOURCE_CODE)!!
            .setOnPreferenceClickListener { pref -> openSummaryUrl(pref) }
    }

    @get:Throws(PackageManager.NameNotFoundException::class)
    @get:Suppress("deprecation")
    private val packageInfo: PackageInfo
        get() {
            val packageManager = requireContext().getPackageManager()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return packageManager.getPackageInfo(
                    requireContext().getPackageName(),
                    PackageManager.PackageInfoFlags.of(0),
                )
            }
            return packageManager.getPackageInfo(requireContext().getPackageName(), 0)
        }

    override fun onResume() {
        super.onResume()
        updateAutoFreezeDelay()
        refreshNecessaryPermissionsStatus()
    }

    private fun refreshNecessaryPermissionsStatus() {
        val ctx = context ?: return
        val personalInstall = ctx.packageManager.canRequestPackageInstalls()
        val workInstall = runCatching { mServiceWork?.hasInstallPackagesPermission() == true }.getOrDefault(false)
        val granted = getString(R.string.file_shuttle_setup_granted)
        val needed = getString(R.string.file_shuttle_setup_needed)
        mPrefPermInstallUnknown?.summary =
            getString(
                R.string.file_shuttle_setup_profile_status,
                if (personalInstall) granted else needed,
                if (workInstall) granted else needed,
            )

        val notifAllowed =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                NotificationManagerCompat.from(ctx).areNotificationsEnabled()
            }
        mPrefPermNotifications?.summary =
            getString(
                if (notifAllowed) R.string.perm_status_allowed else R.string.perm_status_needed,
            )
    }

    private fun openInstallUnknownAppsSettings() {
        val intent =
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", requireContext().packageName, null),
            )
        runCatching { startActivity(intent) }
            .onFailure {
                Toast.makeText(requireContext(), R.string.file_shuttle_setup_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
    }

    private fun openNotificationSettings() {
        val intent =
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
            }
        runCatching { startActivity(intent) }
            .onFailure {
                Toast.makeText(requireContext(), R.string.file_shuttle_setup_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
    }

    private fun openHyperOsAppPermissions() {
        val miuiIntent =
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", requireContext().packageName)
            }
        runCatching { startActivity(miuiIntent) }
            .onFailure {
                val fallback =
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", requireContext().packageName, null),
                    )
                runCatching { startActivity(fallback) }
            }
    }

    private fun updateThemeMode() {
        val current = mManager.themeMode
        mPrefThemeMode?.value = current
        mPrefThemeMode?.summary =
            when (current) {
                ThemeMode.LIGHT -> getString(R.string.settings_theme_mode_light)
                ThemeMode.DARK -> getString(R.string.settings_theme_mode_dark)
                else -> getString(R.string.settings_theme_mode_system)
            }
    }

    private fun updateAutoFreezeDelay() {
        mPrefAutoFreezeDelay!!.setSummary(
            getString(
                R.string.format_minutes,
                mManager.autoFreezeDelay / 60,
            ),
        )
    }

    private fun updateProfileNameSummary() {
        val name = mManager.workProfileName?.trim().orEmpty()
        mPrefRenameProfile?.summary = name.ifEmpty { getString(R.string.fragment_profile_work) }
    }

    private fun updateImageCaptureSummary() {
        val current = mManager.imageCaptureProvider?.trim().orEmpty()
        mPrefImageCaptureProvider?.summary =
            if (current.isEmpty()) {
                getString(R.string.settings_image_capture_provider_default)
            } else {
                current
            }
    }

    private fun updateConnectedAppsSummary() {
        val pref = mPrefConnectedApps ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val allowed =
            runCatching { mServiceWork?.getCrossProfilePackages().orEmpty().filterNotNull() }
                .getOrDefault(emptyList())
        if (allowed.isEmpty()) {
            pref.summary = getString(R.string.settings_connected_apps_none)
            return
        }
        val labels = formatPackageLabels(allowed)
        pref.summary = labels.joinToString(", ")
    }

    private fun updateCrossProfileWidgetsSummary() {
        val pref = mPrefCrossProfileWidgets ?: return
        val allowed =
            runCatching { mServiceWork?.getCrossProfileWidgetProviders().orEmpty().filterNotNull() }
                .getOrDefault(emptyList())
        pref.summary =
            if (allowed.isEmpty()) {
                getString(R.string.settings_cross_profile_widgets_none)
            } else {
                formatPackageLabels(allowed).joinToString(", ")
            }
    }

    private fun formatPackageLabels(packages: List<String>): List<String> {
        val pm = requireContext().packageManager
        return packages
            .map { pkg ->
                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
                    .getOrDefault(pkg)
            }.sortedBy { it.lowercase() }
    }

    private fun showCrossProfileWidgetsDialog() {
        val workService = mServiceWork ?: return
        val initialAllowed =
            runCatching { workService.getCrossProfileWidgetProviders().orEmpty().filterNotNull().toSet() }
                .getOrDefault(emptySet())
        val currentAllowed = initialAllowed.toMutableSet()
        runCatching {
            workService.getApps(
                object : IGetAppsCallback.Stub() {
                    override fun callback(entries: MutableList<ApplicationInfoWrapper>?) {
                        val selfPkg = context?.packageName
                        val apps =
                            entries
                                .orEmpty()
                                .filter { !it.isHidden && it.packageName != selfPkg }
                                .distinctBy { it.packageName }
                                .sortedBy { (it.label ?: it.packageName).lowercase() }
                        activity?.runOnUiThread {
                            if (!isAdded) return@runOnUiThread
                            if (apps.isEmpty()) {
                                Toast
                                    .makeText(
                                        requireContext(),
                                        R.string.settings_connected_apps_empty,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                return@runOnUiThread
                            }
                            val labels = apps.map { (it.label ?: it.packageName) as CharSequence }.toTypedArray()
                            val checked = BooleanArray(apps.size) { idx -> apps[idx].packageName in currentAllowed }
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle(R.string.settings_cross_profile_widgets)
                                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                                    val pkg = apps[which].packageName
                                    if (isChecked) currentAllowed.add(pkg) else currentAllowed.remove(pkg)
                                }.setPositiveButton(android.R.string.ok) { _, _ ->
                                    for (pkg in currentAllowed - initialAllowed) {
                                        runCatching { workService.setCrossProfileWidgetProviderEnabled(pkg, true) }
                                    }
                                    for (pkg in initialAllowed - currentAllowed) {
                                        runCatching { workService.setCrossProfileWidgetProviderEnabled(pkg, false) }
                                    }
                                    updateCrossProfileWidgetsSummary()
                                }.setNegativeButton(android.R.string.cancel, null)
                                .show()
                        }
                    }
                },
                false,
            )
        }
    }

    private fun showConnectedAppsDialog() {
        val workService = mServiceWork ?: return
        val currentAllowed =
            runCatching { workService.getCrossProfilePackages().orEmpty().filterNotNull().toMutableSet() }
                .getOrDefault(mutableSetOf())
        runCatching {
            workService.getApps(
                object : IGetAppsCallback.Stub() {
                    override fun callback(entries: MutableList<ApplicationInfoWrapper>?) {
                        val selfPkg = context?.packageName
                        val apps =
                            entries
                                .orEmpty()
                                .filter { !it.isHidden && it.packageName != selfPkg }
                                .distinctBy { it.packageName }
                                .sortedBy { (it.label ?: it.packageName).lowercase() }
                        activity?.runOnUiThread {
                            if (!isAdded) return@runOnUiThread
                            if (apps.isEmpty()) {
                                Toast
                                    .makeText(
                                        requireContext(),
                                        R.string.settings_connected_apps_empty,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                return@runOnUiThread
                            }
                            val labels = apps.map { (it.label ?: it.packageName) as CharSequence }.toTypedArray()
                            val checked = BooleanArray(apps.size) { idx -> apps[idx].packageName in currentAllowed }
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle(R.string.settings_connected_apps)
                                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                                    val pkg = apps[which].packageName
                                    if (isChecked) currentAllowed.add(pkg) else currentAllowed.remove(pkg)
                                }.setPositiveButton(android.R.string.ok) { _, _ ->
                                    runCatching {
                                        workService.setCrossProfilePackages(ArrayList<String?>(currentAllowed))
                                    }
                                    updateConnectedAppsSummary()
                                }.setNegativeButton(android.R.string.cancel, null)
                                .show()
                        }
                    }
                },
                false,
            )
        }
    }

    private fun updateShortcutPrefixSummary() {
        val current = mManager.shortcutPrefix
        mPrefShortcutPrefix?.summary =
            if (current.isEmpty()) {
                getString(R.string.settings_shortcut_prefix_none)
            } else {
                current
            }
    }

    private fun showShortcutPrefixDialog() {
        val input =
            EditText(requireContext()).apply {
                setText(mManager.shortcutPrefix)
                hint = getString(R.string.settings_shortcut_prefix_hint)
                setSingleLine(true)
            }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_shortcut_prefix)
            .setMessage(R.string.settings_shortcut_prefix_desc)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                mManager.shortcutPrefix = input.text.toString()
                updateShortcutPrefixSummary()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showImageCapturePicker() {
        val workService = mServiceWork ?: return
        val bundle = runCatching { workService.getImageCaptureProviders() }.getOrNull() ?: return
        val components = bundle.getStringArrayList("components").orEmpty()
        val labels = bundle.getStringArrayList("labels").orEmpty()
        val allLabels = listOf(getString(R.string.settings_image_capture_provider_default)) + labels
        val allComponents = listOf("") + components
        val current = mManager.imageCaptureProvider.orEmpty()
        val checkedIndex = allComponents.indexOf(current).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_image_capture_provider)
            .setSingleChoiceItems(allLabels.toTypedArray(), checkedIndex) { dialog, which ->
                val selected = allComponents[which]
                mManager.imageCaptureProvider = selected
                runCatching { workService.setImageCaptureProvider(selected) }
                updateImageCaptureSummary()
                dialog.dismiss()
            }.show()
    }

    private fun showRenameProfileDialog() {
        val input =
            EditText(requireContext()).apply {
                setText(mManager.workProfileName.orEmpty())
                hint = getString(R.string.fragment_profile_work)
                setSingleLine(true)
            }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_rename_work_profile)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    mManager.workProfileName = newName
                    runCatching { mServiceWork?.renameWorkProfile(newName) }
                    updateProfileNameSummary()
                    Toast.makeText(requireContext(), R.string.rename_work_profile_success, Toast.LENGTH_SHORT).show()
                }
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDestroyProfileConfirmation() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.settings_destroy_work_profile)
            .setMessage(R.string.destroy_work_profile_warning)
            .setPositiveButton(R.string.destroy_work_profile_action) { _, _ ->
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.destroy_work_profile_confirm_title)
                    .setMessage(R.string.destroy_work_profile_confirm_message)
                    .setPositiveButton(R.string.destroy_work_profile_action) { _, _ ->
                        runCatching { mServiceWork?.destroyWorkProfile() }
                        LocalStorageManager.instance.setBoolean(LocalStorageManager.PREF_HAS_SETUP, false)
                        ProfileWatcherNotification.sync(requireContext())
                        requireActivity().finishAffinity()
                    }.setNegativeButton(android.R.string.cancel, null)
                    .show()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun exportSettingsToUri(uri: Uri) {
        val snapshot =
            SettingsSnapshot(
                crossProfileFileChooser = mManager.crossProfileFileChooserEnabled,
                crossProfilePicker = mManager.crossProfilePickerEnabled,
                blockContactsSearching = mManager.blockContactsSearchingEnabled,
                paymentStub = mManager.paymentStubEnabled,
                autoFreezeService = mManager.autoFreezeServiceEnabled,
                autoFreezeDelay = mManager.autoFreezeDelay,
                skipForeground = mManager.skipForegroundEnabled,
                appWatcher = mManager.appWatcherEnabled,
                profileWatcher = mManager.profileWatcherEnabled,
                adbSecure = mManager.adbSecureEnabled,
                blockUsbFileTransfer = mManager.blockUsbFileTransferEnabled,
                securityConfirmation = mManager.securityConfirmationEnabled,
                workProfileName = mManager.workProfileName.orEmpty(),
                imageCaptureProvider = mManager.imageCaptureProvider.orEmpty(),
                shortcutPrefix = mManager.shortcutPrefix,
                dynamicShortcutLabels = mManager.dynamicShortcutLabelsEnabled,
                themeMode = mManager.themeMode,
                autoFreezePackages =
                    LocalStorageManager.instance
                        .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE)
                        .filter { it.isNotBlank() },
            )
        val ok =
            runCatching {
                requireContext().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(SettingsBackup.toJson(snapshot).toByteArray(Charsets.UTF_8))
                } ?: return@runCatching false
                true
            }.getOrDefault(false)
        Toast
            .makeText(
                requireContext(),
                if (ok) R.string.settings_export_success else R.string.settings_export_failed,
                Toast.LENGTH_SHORT,
            ).show()
    }

    private fun importSettingsFromUri(uri: Uri) {
        val snapshot =
            runCatching {
                val json =
                    requireContext().contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: return@runCatching null
                SettingsBackup.fromJson(json)
            }.getOrNull()
        if (snapshot == null) {
            Toast.makeText(requireContext(), R.string.settings_import_failed, Toast.LENGTH_LONG).show()
            return
        }

        if (snapshot.crossProfileFileChooser) {
            val canEnableShuttle =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                    FileShuttlePermissionStatus.read(requireContext(), mServiceWork).complete
            mManager.crossProfileFileChooserEnabled = canEnableShuttle
        } else {
            mManager.crossProfileFileChooserEnabled = false
        }
        mManager.crossProfilePickerEnabled = snapshot.crossProfilePicker
        mManager.blockContactsSearchingEnabled = snapshot.blockContactsSearching
        mManager.paymentStubEnabled = snapshot.paymentStub
        mManager.autoFreezeServiceEnabled = snapshot.autoFreezeService
        mManager.autoFreezeDelay = snapshot.autoFreezeDelay
        mManager.skipForegroundEnabled = snapshot.skipForeground
        mManager.appWatcherEnabled = snapshot.appWatcher
        mManager.profileWatcherEnabled = snapshot.profileWatcher
        ProfileWatcherNotification.sync(requireContext())

        mManager.adbSecureEnabled = snapshot.adbSecure
        runCatching { mServiceWork?.setAdbSecure(snapshot.adbSecure) }

        val usbApplied =
            runCatching { mServiceWork?.setUsbFileTransferBlocked(snapshot.blockUsbFileTransfer) == true }.getOrDefault(false)
        if (usbApplied) {
            mManager.blockUsbFileTransferEnabled = snapshot.blockUsbFileTransfer
        }

        mManager.securityConfirmationEnabled = snapshot.securityConfirmation
        mManager.workProfileName = snapshot.workProfileName
        if (snapshot.workProfileName.isNotBlank()) {
            runCatching { mServiceWork?.renameWorkProfile(snapshot.workProfileName) }
        }
        mManager.imageCaptureProvider = snapshot.imageCaptureProvider
        runCatching { mServiceWork?.setImageCaptureProvider(snapshot.imageCaptureProvider) }
        mManager.shortcutPrefix = snapshot.shortcutPrefix
        mManager.dynamicShortcutLabelsEnabled = snapshot.dynamicShortcutLabels
        mManager.themeMode = snapshot.themeMode
        LocalStorageManager.instance.setStringList(
            LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
            snapshot.autoFreezePackages.toTypedArray(),
        )

        syncPreferenceViewsFromManager()
        Toast.makeText(requireContext(), R.string.settings_import_success, Toast.LENGTH_SHORT).show()
    }

    private fun syncPreferenceViewsFromManager() {
        mPrefCrossProfileFileChooser?.isChecked = mManager.crossProfileFileChooserEnabled
        mPrefCrossProfilePicker?.isChecked = mManager.crossProfilePickerEnabled
        mPrefBlockContactsSearching?.isChecked = mManager.blockContactsSearchingEnabled
        mPrefPaymentStub?.isChecked = mManager.paymentStubEnabled
        mPrefAutoFreezeService?.isChecked = mManager.autoFreezeServiceEnabled
        updateAutoFreezeDelay()
        mPrefSkipForeground?.isChecked = mManager.skipForegroundEnabled
        mPrefAppWatcher?.isChecked = mManager.appWatcherEnabled
        mPrefProfileWatcher?.isChecked = mManager.profileWatcherEnabled
        mPrefAdbSecure?.isChecked = mManager.adbSecureEnabled
        mPrefBlockUsb?.isChecked = mManager.blockUsbFileTransferEnabled
        mPrefSecurityConfirm?.isChecked = mManager.securityConfirmationEnabled
        updateProfileNameSummary()
        updateImageCaptureSummary()
        updateShortcutPrefixSummary()
        mPrefDynamicShortcutLabels?.isChecked = mManager.dynamicShortcutLabelsEnabled
        updateThemeMode()
    }

    private fun requireSecurityConfirmation(onVerified: () -> Unit) {
        val km = requireContext().getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isDeviceSecure) {
            onVerified()
            return
        }
        @Suppress("deprecation")
        val confirmIntent =
            km.createConfirmDeviceCredentialIntent(
                getString(R.string.settings_security_confirmation),
                getString(R.string.security_confirmation_prompt),
            )
        if (confirmIntent == null) {
            onVerified()
            return
        }
        mPendingSecurityAction = onVerified
        mSecurityConfirmLauncher.launch(confirmIntent)
    }

    private fun openSummaryUrl(pref: Preference): Boolean {
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setData(Uri.parse(pref.getSummary().toString()))
        startActivity(intent)
        return true
    }

    override fun onPreferenceChange(
        preference: Preference,
        newState: Any?,
    ): Boolean {
        if (preference === mPrefCrossProfileFileChooser) {
            val enabled = newState as Boolean
            if (!enabled) {
                mManager.crossProfileFileChooserEnabled = false
                return true
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                !FileShuttlePermissionStatus.read(requireContext(), mServiceWork).complete
            ) {
                if (childFragmentManager.findFragmentByTag(FILE_SHUTTLE_SETUP) == null) {
                    FileShuttleSetupDialog().showNow(childFragmentManager, FILE_SHUTTLE_SETUP)
                }
                return false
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

            val hasPermission =
                ensureSpecialAccessPermission(
                    CheckPermissionCallback {
                        try {
                            return@CheckPermissionCallback mServiceWork!!.hasUsageStatsPermission() &&
                                Utility.checkUsageStatsPermission(
                                    requireContext(),
                                )
                        } catch (e: RemoteException) {
                            return@CheckPermissionCallback false
                        }
                    },
                    R.string.request_usage_stats,
                    Settings.ACTION_USAGE_ACCESS_SETTINGS,
                )

            if (!hasPermission) return false

            mManager.skipForegroundEnabled = true
            return true
        } else if (preference === mPrefPaymentStub) {
            mManager.paymentStubEnabled = newState as Boolean
            return true
        } else if (preference === mPrefAdbSecure) {
            val enabled = newState as Boolean
            if (!enabled && mManager.securityConfirmationEnabled) {
                requireSecurityConfirmation {
                    mManager.adbSecureEnabled = false
                    runCatching { mServiceWork?.setAdbSecure(false) }
                    mPrefAdbSecure?.isChecked = false
                }
                return false
            }
            mManager.adbSecureEnabled = enabled
            runCatching { mServiceWork?.setAdbSecure(enabled) }
            return true
        } else if (preference === mPrefBlockUsb) {
            val enabled = newState as Boolean
            if (!enabled && mManager.securityConfirmationEnabled) {
                requireSecurityConfirmation {
                    val ok = runCatching { mServiceWork?.setUsbFileTransferBlocked(false) == true }.getOrDefault(false)
                    if (ok) {
                        mManager.blockUsbFileTransferEnabled = false
                        mPrefBlockUsb?.isChecked = false
                    }
                }
                return false
            }
            val ok = runCatching { mServiceWork?.setUsbFileTransferBlocked(enabled) == true }.getOrDefault(false)
            if (!ok) {
                Toast.makeText(requireContext(), R.string.settings_block_usb_file_transfer_unsupported, Toast.LENGTH_LONG).show()
                return false
            }
            mManager.blockUsbFileTransferEnabled = enabled
            return true
        } else if (preference === mPrefSecurityConfirm) {
            val enabled = newState as Boolean
            if (!enabled) {
                requireSecurityConfirmation {
                    mManager.securityConfirmationEnabled = false
                    mPrefSecurityConfirm?.isChecked = false
                }
                return false
            }
            mManager.securityConfirmationEnabled = true
            return true
        } else if (preference === mPrefAppWatcher) {
            mManager.appWatcherEnabled = newState as Boolean
            return true
        } else if (preference === mPrefProfileWatcher) {
            val enabled = newState as Boolean
            mManager.profileWatcherEnabled = enabled
            ProfileWatcherNotification.sync(requireContext())
            return true
        } else if (preference === mPrefThemeMode) {
            mManager.themeMode = ThemeMode.normalize(newState as String?)
            updateThemeMode()
            return true
        } else if (preference === mPrefDynamicShortcutLabels) {
            mManager.dynamicShortcutLabelsEnabled = newState as Boolean
            return true
        } else {
            return false
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    internal fun fileShuttlePermissionStatus(): FileShuttlePermissionStatus =
        FileShuttlePermissionStatus.read(requireContext(), mServiceWork)

    internal fun onFileShuttleSetupComplete() {
        mManager.crossProfileFileChooserEnabled = true
        mPrefCrossProfileFileChooser?.isChecked = true
    }

    private fun interface CheckPermissionCallback {
        fun check(): Boolean
    }

    private fun ensureSpecialAccessPermission(
        checkPermission: CheckPermissionCallback,
        alertRes: Int,
        settingsAction: String?,
    ): Boolean {
        if (!checkPermission.check()) {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(alertRes)
                .setPositiveButton(
                    android.R.string.ok,
                    DialogInterface.OnClickListener { dialog: DialogInterface?, which: Int ->
                        startActivity(
                            Intent(settingsAction),
                        )
                    },
                ).setNegativeButton(
                    android.R.string.cancel,
                    DialogInterface.OnClickListener { dialog: DialogInterface?, which: Int -> dialog!!.dismiss() },
                ).show()
            return false
        } else {
            return true
        }
    }

    companion object {
        private const val SETTINGS_VERSION = "settings_version"
        private const val FILE_SHUTTLE_SETUP = "file_shuttle_setup"
        private const val SETTINGS_SOURCE_CODE = "settings_source_code"
        private const val SETTINGS_PERM_INSTALL_UNKNOWN = "settings_perm_install_unknown"
        private const val SETTINGS_PERM_NOTIFICATIONS = "settings_perm_notifications"
        private const val SETTINGS_PERM_HYPEROS = "settings_perm_hyperos_start_apps"
        private const val SETTINGS_CROSS_PROFILE_FILE_CHOOSER = "settings_cross_profile_file_chooser"
        private const val SETTINGS_CROSS_PROFILE_PICKER = "settings_cross_profile_picker"
        private const val SETTINGS_BLOCK_CONTACTS_SEARCHING = "settings_block_contacts_searching"
        private const val SETTINGS_CONNECTED_APPS = "settings_connected_apps"
        private const val SETTINGS_CROSS_PROFILE_WIDGETS = "settings_cross_profile_widgets"
        private const val SETTINGS_AUTO_FREEZE_SERVICE = "settings_auto_freeze_service"
        private const val SETTINGS_AUTO_FREEZE_DELAY = "settings_auto_freeze_delay"
        private const val SETTINGS_SKIP_FOREGROUND = "settings_dont_freeze_foreground"
        private const val SETTINGS_PAYMENT_STUB = "settings_payment_stub"
        private const val SETTINGS_IMAGE_CAPTURE_PROVIDER = "settings_image_capture_provider"
        private const val SETTINGS_SHORTCUT_PREFIX = "settings_shortcut_prefix"
        private const val SETTINGS_DYNAMIC_SHORTCUT_LABELS = "settings_dynamic_shortcut_labels"
        private const val SETTINGS_THEME_MODE = "settings_theme_mode"
        private const val SETTINGS_PERMISSION_SUPERVISION = "settings_permission_supervision"
        private const val SETTINGS_ADB_SECURE = "settings_adb_secure"
        private const val SETTINGS_BLOCK_USB_FILE_TRANSFER = "settings_block_usb_file_transfer"
        private const val SETTINGS_SECURITY_CONFIRMATION = "settings_security_confirmation"
        private const val SETTINGS_APP_WATCHER = "settings_app_watcher"
        private const val SETTINGS_PROFILE_WATCHER = "settings_profile_watcher"
        private const val SETTINGS_EXPORT_BACKUP = "settings_export_backup"
        private const val SETTINGS_IMPORT_BACKUP = "settings_import_backup"
        private const val SETTINGS_RENAME_WORK_PROFILE = "settings_rename_work_profile"
        private const val SETTINGS_REPAIR_WORK_PROFILE = "settings_repair_work_profile"
        private const val SETTINGS_DESTROY_WORK_PROFILE = "settings_destroy_work_profile"

        private val AUTO_FREEZE_DELAY_SECONDS = intArrayOf(0, 60, 2 * 60, 5 * 60)
    }
}
