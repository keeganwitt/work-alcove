package com.github.keeganwitt.workalcove.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.os.UserManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.MigrationFiles
import com.github.keeganwitt.workalcove.core.MigrationPlanner
import com.github.keeganwitt.workalcove.core.ScannedWorkApp
import com.github.keeganwitt.workalcove.services.IAppInstallCallback
import com.github.keeganwitt.workalcove.services.IGetAppsCallback
import com.github.keeganwitt.workalcove.services.IStartActivityProxy
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import com.github.keeganwitt.workalcove.util.Utility
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MigrationActivity : AppCompatActivity() {
    private lateinit var model: MigrationViewModel
    private lateinit var scannedHint: TextView
    private lateinit var scannedList: LinearLayout
    private lateinit var setupProfileButton: MaterialButton
    private lateinit var recloneButton: MaterialButton
    private var mServiceWork: IWorkProfileService? = null

    private val setUpProfile =
        registerForActivityResult(SetupWizardActivity.SetupWizardContract()) { completed ->
            updateSetupProfileButtonState()
            if (completed || Utility.isWorkProfileAvailable(this)) {
                showFeedback(getString(R.string.migration_setup_profile_done))
            }
        }

    private val selectFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
            if (files.isNotEmpty()) model.backUp(files)
        }

    private val selectDestination =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
            if (folder != null) model.restore(folder)
        }

    private val bindWorkServiceLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::onWorkServiceBound)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val userManager = getSystemService(UserManager::class.java)
        val personalStorage =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                !userManager.isManagedProfile
            } else {
                userManager.isSystemUser
            }
        if (!personalStorage) {
            Toast.makeText(this, R.string.migration_use_personal, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(R.layout.activity_migration)
        val root = findViewById<View>(R.id.migration_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val padding = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }

        model = ViewModelProvider(this)[MigrationViewModel::class.java]
        scannedHint = findViewById(R.id.migration_scanned_hint)
        scannedList = findViewById(R.id.migration_scanned_list)

        val scanApps = findViewById<MaterialButton>(R.id.migration_scan_apps)
        val backup = findViewById<MaterialButton>(R.id.migration_backup)
        setupProfileButton = findViewById(R.id.migration_setup_profile)
        recloneButton = findViewById(R.id.migration_reclone)
        val restore = findViewById<MaterialButton>(R.id.migration_restore)
        val settings = findViewById<MaterialButton>(R.id.migration_settings)
        val status = findViewById<TextView>(R.id.migration_status)

        scanApps.setOnClickListener { scanExistingWorkProfileApps() }
        backup.setOnClickListener { selectFiles.launch(arrayOf("*/*")) }
        setupProfileButton.setOnClickListener { setUpProfile.launch(null) }
        recloneButton.setOnClickListener { startRecloneFlow() }
        restore.setOnClickListener { selectDestination.launch(null) }
        settings.setOnClickListener { Utility.openWorkProfileSettings(this) }
        findViewById<MaterialButton>(R.id.migration_done).setOnClickListener {
            if (isTaskRoot && Utility.isWorkProfileAvailable(this)) {
                startActivity(Intent(this, MainActivity::class.java))
            }
            finish()
        }

        renderScannedApps()
        updateSetupProfileButtonState()

        model.state.observe(this) { state ->
            scanApps.isEnabled = !state.busy
            backup.isEnabled = !state.busy
            restore.isEnabled = !state.busy && state.backups.isNotEmpty()
            settings.isEnabled = !state.busy
            updateSetupProfileButtonState()
            status.text =
                buildList {
                    if (state.busy) add(getString(R.string.migration_copying))
                    val result = state.result
                    if (result != null) {
                        add(getString(R.string.migration_verified, result.verified))
                        if (result.failed.isNotEmpty()) {
                            add(getString(R.string.migration_failed, result.failed.joinToString(", ")))
                        }
                    }
                    add(
                        if (state.backups.isEmpty()) {
                            getString(R.string.migration_no_files)
                        } else {
                            getString(R.string.migration_saved_files, state.backups.joinToString("\n"))
                        },
                    )
                }.joinToString("\n\n")
        }
    }

    override fun onResume() {
        super.onResume()
        updateSetupProfileButtonState()
    }

    override fun onDestroy() {
        runCatching { mServiceWork?.stopWorkProfileService(true) }
        mServiceWork = null
        super.onDestroy()
    }

    private fun scanExistingWorkProfileApps() {
        val workUser = Utility.getManagedProfileUserHandle(this)
        val launcherApps = getSystemService(LauncherApps::class.java)
        if (workUser == null || launcherApps == null) {
            showFeedback(getString(R.string.migration_scan_no_profile))
            return
        }
        val systemMask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        val scanned =
            runCatching {
                launcherApps
                    .getActivityList(null, workUser)
                    .map { info ->
                        ScannedWorkApp(
                            packageName = info.applicationInfo.packageName,
                            label = info.label.toString(),
                            isSystem = (info.applicationInfo.flags and systemMask) != 0,
                        )
                    }
            }.getOrDefault(emptyList())
                .let { MigrationPlanner.filterMigratableApps(it) }

        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        if (scanned.isEmpty()) {
            preferences.edit {
                remove(KEY_SCANNED_APPS)
                remove(KEY_EXCLUDED_APPS)
            }
            renderScannedApps()
            showFeedback(getString(R.string.migration_scan_empty))
            return
        }

        val defaultExcluded = scanned.filter { it.isSystem }.map { it.packageName }.toSet()
        preferences.edit {
            putString(KEY_SCANNED_APPS, MigrationPlanner.serialize(scanned))
            putStringSet(KEY_EXCLUDED_APPS, defaultExcluded)
        }
        renderScannedApps()
        showFeedback(getString(R.string.migration_scan_found, scanned.size))
    }

    private fun renderScannedApps() {
        val scanned = loadScannedApps()
        val excluded = loadExcludedPackages()
        scannedList.removeAllViews()
        val hasApps = scanned.isNotEmpty()
        scannedHint.visibility = if (hasApps) View.VISIBLE else View.GONE
        scannedList.visibility = if (hasApps) View.VISIBLE else View.GONE
        val userApps = scanned.filterNot { it.isSystem }
        val systemApps = scanned.filter { it.isSystem }

        fun addAppCheckbox(app: ScannedWorkApp) {
            val checkbox =
                MaterialCheckBox(this).apply {
                    text = app.label
                    isChecked = app.packageName !in excluded
                    setOnCheckedChangeListener { _, isChecked ->
                        setPackageExcluded(app.packageName, !isChecked)
                        updateRecloneButtonState()
                    }
                }
            scannedList.addView(checkbox)
        }

        userApps.forEach(::addAppCheckbox)
        if (systemApps.isNotEmpty()) {
            val label =
                TextView(this).apply {
                    setText(R.string.migration_scanned_system_label)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
                    val topMargin =
                        if (userApps.isNotEmpty()) {
                            (12 * resources.displayMetrics.density).toInt()
                        } else {
                            (
                                4 *
                                    resources.displayMetrics.density
                            ).toInt()
                        }
                    setPadding(0, topMargin, 0, (4 * resources.displayMetrics.density).toInt())
                }
            scannedList.addView(label)
            systemApps.forEach(::addAppCheckbox)
        }
        updateRecloneButtonState()
    }

    private fun showFeedback(message: String) {
        Snackbar.make(findViewById(R.id.migration_root), message, Snackbar.LENGTH_LONG).show()
    }

    private fun loadScannedApps(): List<ScannedWorkApp> {
        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        return MigrationPlanner.deserialize(preferences.getString(KEY_SCANNED_APPS, null))
    }

    private fun loadExcludedPackages(): Set<String> {
        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        return preferences.getStringSet(KEY_EXCLUDED_APPS, emptySet()).orEmpty()
    }

    private fun setPackageExcluded(
        packageName: String,
        excluded: Boolean,
    ) {
        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        val updated = HashSet(loadExcludedPackages())
        if (excluded) updated.add(packageName) else updated.remove(packageName)
        preferences.edit { putStringSet(KEY_EXCLUDED_APPS, updated) }
    }

    private fun loadSelectedScannedApps(): List<ScannedWorkApp> {
        val excluded = loadExcludedPackages()
        return loadScannedApps().filterNot { it.packageName in excluded }
    }

    private fun updateSetupProfileButtonState() {
        val busy = model.state.value?.busy == true
        setupProfileButton.isEnabled =
            !busy && !Utility.hasOtherWorkProfile(this) && !Utility.isWorkProfileAvailable(this)
    }

    private fun updateRecloneButtonState() {
        recloneButton.isEnabled = loadSelectedScannedApps().isNotEmpty()
    }

    private fun startRecloneFlow() {
        val scanned = loadSelectedScannedApps()
        if (scanned.isEmpty()) {
            showFeedback(getString(R.string.migration_reclone_none_scanned))
            return
        }
        if (!Utility.isWorkProfileAvailable(this)) {
            showFeedback(getString(R.string.migration_reclone_not_ready))
            return
        }
        if (mServiceWork != null) {
            buildAndShowReclonePlan(scanned)
            return
        }
        val intent = Intent(DummyActivity.START_SERVICE)
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            Utility.transferIntentToProfile(this, intent)
            bindWorkServiceLauncher.launch(intent)
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.migration_reclone_not_ready, Toast.LENGTH_LONG).show()
        }
    }

    private fun onWorkServiceBound(result: ActivityResult) {
        val binder = result.data?.getBundleExtra("extra")?.getBinder("service")
        if (result.resultCode != RESULT_OK || binder == null) {
            Toast.makeText(this, R.string.work_profile_connection_failed, Toast.LENGTH_LONG).show()
            return
        }
        mServiceWork = IWorkProfileService.Stub.asInterface(binder)
        runCatching {
            mServiceWork!!.setStartActivityProxy(
                object : IStartActivityProxy.Stub() {
                    override fun startActivity(intent: Intent) {
                        val dummyIntent = Intent(intent.action)
                        Utility.transferIntentToProfileUnsigned(this@MigrationActivity, dummyIntent)
                        intent.component = dummyIntent.component
                        this@MigrationActivity.startActivity(intent)
                    }
                },
            )
        }
        buildAndShowReclonePlan(loadSelectedScannedApps())
    }

    private fun buildAndShowReclonePlan(scanned: List<ScannedWorkApp>) {
        val workService = mServiceWork ?: return
        runCatching {
            workService.getApps(
                object : IGetAppsCallback.Stub() {
                    override fun callback(entries: MutableList<ApplicationInfoWrapper>?) {
                        val workPkgs = entries.orEmpty().mapTo(HashSet()) { it.packageName }
                        val mainApps = getMainProfileAppsByPackage()
                        val plan = MigrationPlanner.plan(scanned, mainApps.keys, workPkgs)
                        runOnUiThread {
                            showReclonePlanDialog(plan, mainApps)
                        }
                    }
                },
                false,
            )
        }
    }

    private fun getMainProfileAppsByPackage(): Map<String, ApplicationInfoWrapper> {
        val pm = packageManager
        val installed =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                pm.getInstalledApplications(0)
            }
        return installed.associate { app ->
            app.packageName to ApplicationInfoWrapper(app).loadLabel(pm)
        }
    }

    private fun showReclonePlanDialog(
        plan: com.github.keeganwitt.workalcove.core.ReclonePlan,
        mainApps: Map<String, ApplicationInfoWrapper>,
    ) {
        val summary =
            buildList {
                add(getString(R.string.migration_reclone_plan_cloneable, plan.cloneableFromMain.size))
                if (plan.alreadyInWork.isNotEmpty()) {
                    add(getString(R.string.migration_reclone_plan_already, plan.alreadyInWork.size))
                }
                if (plan.manualReinstall.isNotEmpty()) {
                    val names = plan.manualReinstall.joinToString("\n") { "• ${it.label} (${it.packageName})" }
                    add(getString(R.string.migration_reclone_plan_manual, plan.manualReinstall.size, names))
                }
            }.joinToString("\n\n")

        val dialog =
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.migration_reclone_dialog_title)
                .setMessage(summary)
                .setNegativeButton(android.R.string.cancel, null)

        if (plan.cloneableFromMain.isNotEmpty()) {
            val wrappers = plan.cloneableFromMain.mapNotNull { mainApps[it.packageName] }
            dialog.setPositiveButton(getString(R.string.migration_reclone_start, wrappers.size)) { _, _ ->
                cloneAppsSequentially(wrappers, 0, 0)
            }
        }
        dialog.show()
    }

    private fun cloneAppsSequentially(
        apps: List<ApplicationInfoWrapper>,
        index: Int,
        succeeded: Int,
    ) {
        if (index >= apps.size) {
            showFeedback(getString(R.string.migration_reclone_done, succeeded, apps.size))
            return
        }
        val workService = mServiceWork ?: return
        val app = apps[index]
        val callback =
            object : IAppInstallCallback.Stub() {
                override fun callback(result: Int) {
                    runOnUiThread {
                        val nextSucceeded = if (result == RESULT_OK) succeeded + 1 else succeeded
                        cloneAppsSequentially(apps, index + 1, nextSucceeded)
                    }
                }
            }
        try {
            workService.installApp(app, callback)
        } catch (_: RemoteException) {
            cloneAppsSequentially(apps, index + 1, succeeded)
        }
    }

    companion object {
        private const val PREFS_MIGRATION = "migration"
        private const val KEY_SCANNED_APPS = "scanned_apps"
        private const val KEY_EXCLUDED_APPS = "excluded_apps"
    }
}

internal class MigrationViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val files = MigrationFiles(application)
    val state = MutableLiveData(State(backups = files.backups()))

    fun backUp(uris: List<Uri>) = transfer { files.backUp(uris) }

    fun restore(folder: Uri) = transfer { files.restore(folder) }

    private fun transfer(action: () -> MigrationFiles.Result) {
        if (state.value?.busy == true) return
        state.value = State(backups = files.backups(), busy = true)
        viewModelScope.launch {
            state.value =
                withContext(Dispatchers.IO) {
                    val result = action()
                    State(backups = files.backups(), result = result)
                }
        }
    }

    data class State(
        val backups: List<String>,
        val busy: Boolean = false,
        val result: MigrationFiles.Result? = null,
    )
}
