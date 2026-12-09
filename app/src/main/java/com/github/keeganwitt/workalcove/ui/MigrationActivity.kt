package com.github.keeganwitt.workalcove.ui

import android.app.Application
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.os.UserManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MigrationActivity : AppCompatActivity() {
    private lateinit var model: MigrationViewModel
    private lateinit var checklistInput: TextInputEditText
    private lateinit var recloneButton: MaterialButton
    private var mServiceWork: IWorkProfileService? = null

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
        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        checklistInput =
            findViewById<TextInputEditText>(R.id.migration_checklist).apply {
                setText(preferences.getString(KEY_CHECKLIST, ""))
                doAfterTextChanged { text ->
                    preferences.edit { putString(KEY_CHECKLIST, text.toString()) }
                }
            }

        val scanApps = findViewById<MaterialButton>(R.id.migration_scan_apps)
        val backup = findViewById<MaterialButton>(R.id.migration_backup)
        recloneButton = findViewById(R.id.migration_reclone)
        val restore = findViewById<MaterialButton>(R.id.migration_restore)
        val settings = findViewById<MaterialButton>(R.id.migration_settings)
        val status = findViewById<TextView>(R.id.migration_status)

        scanApps.setOnClickListener { scanExistingWorkProfileApps() }
        backup.setOnClickListener { selectFiles.launch(arrayOf("*/*")) }
        recloneButton.setOnClickListener { startRecloneFlow() }
        restore.setOnClickListener { selectDestination.launch(null) }
        settings.setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        findViewById<MaterialButton>(R.id.migration_done).setOnClickListener { finish() }

        updateRecloneButtonState()

        model.state.observe(this) { state ->
            scanApps.isEnabled = !state.busy
            backup.isEnabled = !state.busy
            restore.isEnabled = !state.busy && state.backups.isNotEmpty()
            settings.isEnabled = !state.busy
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

    override fun onDestroy() {
        runCatching { mServiceWork?.stopWorkProfileService(true) }
        mServiceWork = null
        super.onDestroy()
    }

    private fun scanExistingWorkProfileApps() {
        val workUser = Utility.getManagedProfileUserHandle(this)
        val launcherApps = getSystemService(LauncherApps::class.java)
        if (workUser == null || launcherApps == null) {
            Toast.makeText(this, R.string.migration_scan_no_profile, Toast.LENGTH_LONG).show()
            return
        }
        val scanned =
            runCatching {
                launcherApps.getActivityList(null, workUser).map { info ->
                    ScannedWorkApp(
                        packageName = info.applicationInfo.packageName,
                        label = info.label.toString(),
                    )
                }
            }.getOrDefault(emptyList())
                .let { MigrationPlanner.filterMigratableApps(it) }

        if (scanned.isEmpty()) {
            Toast.makeText(this, R.string.migration_scan_empty, Toast.LENGTH_LONG).show()
            return
        }

        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        preferences.edit { putString(KEY_SCANNED_APPS, MigrationPlanner.serialize(scanned)) }
        val merged = MigrationPlanner.mergeIntoChecklist(checklistInput.text?.toString().orEmpty(), scanned)
        checklistInput.setText(merged)
        updateRecloneButtonState()
        Toast.makeText(this, getString(R.string.migration_scan_found, scanned.size), Toast.LENGTH_LONG).show()
    }

    private fun loadScannedApps(): List<ScannedWorkApp> {
        val preferences = getSharedPreferences(PREFS_MIGRATION, MODE_PRIVATE)
        return MigrationPlanner.deserialize(preferences.getString(KEY_SCANNED_APPS, null))
    }

    private fun updateRecloneButtonState() {
        recloneButton.isEnabled = loadScannedApps().isNotEmpty()
    }

    private fun startRecloneFlow() {
        val scanned = loadScannedApps()
        if (scanned.isEmpty()) {
            Toast.makeText(this, R.string.migration_reclone_none_scanned, Toast.LENGTH_LONG).show()
            return
        }
        if (!Utility.isWorkProfileAvailable(this)) {
            Toast.makeText(this, R.string.migration_reclone_not_ready, Toast.LENGTH_LONG).show()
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
        buildAndShowReclonePlan(loadScannedApps())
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

    @Suppress("deprecation")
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
            Toast.makeText(this, getString(R.string.migration_reclone_done, succeeded, apps.size), Toast.LENGTH_LONG).show()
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
        private const val KEY_CHECKLIST = "checklist"
        private const val KEY_SCANNED_APPS = "scanned_apps"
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
