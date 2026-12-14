package com.github.keeganwitt.workalcove.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.MainThread
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.textfield.TextInputEditText
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.WorkAlcoveApplication
import com.github.keeganwitt.workalcove.core.AppCapabilityFilter
import com.github.keeganwitt.workalcove.services.IAppInstallCallback
import com.github.keeganwitt.workalcove.services.IStartActivityProxy
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.services.ProfileWatcherNotification
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.UriForwardProxy
import com.github.keeganwitt.workalcove.util.Utility

class MainActivity : AppCompatActivity() {
    private val mStartSetup = registerForActivityResult(SetupWizardActivity.SetupWizardContract(), ::setupWizardCb)
    private val mResumeSetup = registerForActivityResult(SetupWizardActivity.ResumeSetupContract(), ::setupWizardCb)
    private val mSelectApk = registerForActivityResult(ActivityResultContracts.OpenDocument(), ::onApkSelected)
    private val mSelectFilesToSend =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::onFilesSelectedToSend)

    private val mBindWorkService =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
            ::bindWorkServiceCb,
        )
    private var workConnectionError: AlertDialog? = null
    private var mStorage: LocalStorageManager? = null
    private var mUiViewModel: MainUiViewModel? = null
    private var mPager: ViewPager2? = null

    // Flag to avoid double-killing our services while restarting
    private var mRestarting = false

    // Two services running in main / work profile
    private var mServiceMain: IWorkProfileService? = null
    private var mServiceWork: IWorkProfileService? = null

    // Show all applications or not
    // default to false
    var mShowAll: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        this.enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        mUiViewModel = ViewModelProvider(this)[MainUiViewModel::class.java]
        setSupportActionBar(findViewById<Toolbar>(R.id.main_toolbar))

        initSearch()
        mStorage = LocalStorageManager.instance

        if (Utility.isProfileOwner(this)) {
            // We are now in our own profile
            // We should never start the main activity here.
            Log.d("MainActivity", "started in user profile. stopping.")
            finish()
        } else {
            init()
        }
    }

    private fun initSearch() {
        val search = findViewById<TextInputEditText>(R.id.main_search_text)
        search.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {
                }

                override fun onTextChanged(
                    s: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    mUiViewModel!!.setSearchQuery(s.toString().lowercase().trim { it <= ' ' })
                }

                override fun afterTextChanged(s: Editable?) {
                }
            },
        )
    }

    private fun init() {
        val storage = checkNotNull(mStorage)
        val settingUp = storage.getBoolean(LocalStorageManager.PREF_IS_SETTING_UP)
        val hasSetup = storage.getBoolean(LocalStorageManager.PREF_HAS_SETUP)
        if ((settingUp || !hasSetup) && !Utility.isWorkProfileAvailable(this)) {
            val setupLauncher = if (settingUp) mResumeSetup else mStartSetup
            setupLauncher.launch(null)
            return
        }

        SettingsManager.instance.applyAll()
        ProfileWatcherNotification.sync(this)
        bindServices()
    }

    private fun setupWizardCb(result: Boolean) {
        if (result) {
            init()
        } else {
            finish()
        }
    }

    private fun bindServices() {
        // Bind to the service provided by this app in main user
        // The service in main profile doesn't need to be foreground
        // because this activity will hold a ServiceConnection to the service
        (getApplication() as WorkAlcoveApplication).bindWorkProfileService(
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    mServiceMain = IWorkProfileService.Stub.asInterface(service)
                    bindWorkService()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    // dummy
                }
            },
            false,
        )
    }

    private fun bindWorkService() {
        val intent = Intent(DummyActivity.START_SERVICE)
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            Utility.transferIntentToProfile(this, intent)
        } catch (e: IllegalStateException) {
            // This exception implies a missing work profile, NOT a disabled work profile
            // which means that the work profile does not even exist
            // in the first place.
            mStorage!!.setBoolean(LocalStorageManager.PREF_HAS_SETUP, false)
            Toast
                .makeText(this, getString(R.string.work_profile_not_found), Toast.LENGTH_LONG)
                .show()
            finish()
            return
        }
        mBindWorkService.launch(intent)
    }

    private fun bindWorkServiceCb(result: ActivityResult) {
        if (isFinishing || isDestroyed || mServiceWork != null) return

        val binder = result.data?.getBundleExtra("extra")?.getBinder("service")
        if (result.resultCode != RESULT_OK || binder == null) {
            if (workConnectionError?.isShowing != true) {
                workConnectionError =
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.work_profile_connection_failed)
                        .setPositiveButton(R.string.work_profile_connection_retry) { _, _ -> bindWorkService() }
                        .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                        .setOnDismissListener { workConnectionError = null }
                        .setCancelable(false)
                        .show()
            }
            return
        }

        workConnectionError?.dismiss()
        mServiceWork = IWorkProfileService.Stub.asInterface(binder)
        registerStartActivityProxies()
        buildView()
    }

    private fun buildView() {
        // Finally we can build the view
        // Find all the views
        mPager = findViewById(R.id.main_pager)
        val nav = findViewById<BottomNavigationView>(R.id.main_bottom_navigation)
        updateWorkTabTitle()

        // Initialize the ViewPager and the tab
        // All the remaining work will be done in the fragments
        mPager!!.setAdapter(
            object : FragmentStateAdapter(this) {
                override fun createFragment(position: Int): Fragment {
                    if (position == 0) {
                        return AppListFragment.newInstance(checkNotNull(mServiceMain), false)
                    } else if (position == 1) {
                        return AppListFragment.newInstance(checkNotNull(mServiceWork), true)
                    } else {
                        throw RuntimeException("How did this happen?")
                    }
                }

                override fun getItemCount(): Int = 2
            },
        )
        mPager!!.registerOnPageChangeCallback(
            object : OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    val menuIds =
                        intArrayOf(
                            R.id.bottom_navigation_main,
                            R.id.bottom_navigation_work,
                        )
                    nav.setSelectedItemId(menuIds[position])
                }
            },
        )
        nav.setOnItemSelectedListener(
            NavigationBarView.OnItemSelectedListener { item: MenuItem ->
                val itemId = item.getItemId()
                if (itemId == R.id.bottom_navigation_main) {
                    mPager!!.setCurrentItem(0)
                } else if (itemId == R.id.bottom_navigation_work) {
                    mPager!!.setCurrentItem(1)
                }
                true
            },
        )
    }

    // Get the service on the other side
    // remote (work) -> main
    // main -> remote (work)
    fun getOtherService(isRemote: Boolean): IWorkProfileService? = if (isRemote) mServiceMain else mServiceWork

    fun servicesAlive(): Boolean {
        try {
            mServiceMain!!.ping()
        } catch (e: Exception) {
            return false
        }

        try {
            mServiceWork!!.ping()
        } catch (e: Exception) {
            return false
        }

        return true
    }

    private fun registerStartActivityProxies() {
        try {
            mServiceMain!!.setStartActivityProxy(
                object : IStartActivityProxy.Stub() {
                    @Throws(RemoteException::class)
                    override fun startActivity(intent: Intent?) {
                        this@MainActivity.startActivity(intent)
                    }
                },
            )

            mServiceWork!!.setStartActivityProxy(
                object : IStartActivityProxy.Stub() {
                    @Throws(RemoteException::class)
                    override fun startActivity(intent: Intent) {
                        // Using the full intent may cause the package manager to
                        // fail to find the DummyActivity inside profile.
                        // Instead we try to use an empty intent with only the action
                        // and then extract the correct component name
                        val dummyIntent = Intent(intent.getAction())
                        Utility.transferIntentToProfileUnsigned(this@MainActivity, dummyIntent)
                        intent.setComponent(dummyIntent.getComponent())
                        this@MainActivity.startActivity(intent)
                    }
                },
            )
        } catch (e: RemoteException) {
            throw RuntimeException(e)
        }
    }

    private fun updateWorkTabTitle() {
        val nav = findViewById<BottomNavigationView>(R.id.main_bottom_navigation) ?: return
        val customName = SettingsManager.instance.workProfileName?.trim().orEmpty()
        nav.menu.findItem(R.id.bottom_navigation_work)?.title =
            customName.ifEmpty { getString(R.string.fragment_profile_work) }
    }

    override fun onResume() {
        super.onResume()
        updateWorkTabTitle()
        if (mServiceMain != null && mServiceWork != null && !servicesAlive()) {
            // First, ensure that the services are killed before we restart
            // Otherwise, the system will reuse the services and the new activity
            // will end up depending on those old services that we are going to kill
            // in onDestroy()
            doOnDestroy()

            // Tell the onDestroy() logic that we are restarting. Do not kill the
            // KillerService again because the new activity will be starting a new one
            mRestarting = true

            // Restart the activity if the services are no longer alive
            // This might be caused by KillerService being destroyed and
            // bringing all the other services with it
            // Restart with a fresh, explicit launcher intent. Never re-launch the external
            // intent that originally reached this exported activity.
            val intent: Intent = createRestartIntent(this)
            finish()
            startActivity(intent)
        }
    }

    override fun onDestroy() {
        workConnectionError?.dismiss()
        super.onDestroy()

        // DO NOT kill anything if we are restarting
        // by the time this method is called, the new
        // activity could have started those services
        // again. We will mess up the new activity
        // if we kill again.
        if (!mRestarting) doOnDestroy()
    }

    private fun doOnDestroy() {
        Utility.killWorkProfileServices(mServiceMain, mServiceWork)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        val inflater = getMenuInflater()
        inflater.inflate(R.menu.main_activity_menu, menu)
        return true
    }

    override fun onContextMenuClosed(menu: Menu) {
        super.onContextMenuClosed(menu)
        mUiViewModel!!.contextMenuClosed(mPager != null && mPager!!.getCurrentItem() == 1)
    }

    @MainThread
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val itemId = item.getItemId()
        if (itemId == R.id.main_menu_freeze_all) {
            // This is the same as clicking on the batch freeze shortcut
            // so we just forward the request to DummyActivity
            val intent: Intent = Intent(DummyActivity.PUBLIC_FREEZE_ALL)
            intent.setComponent(ComponentName(this, DummyActivity::class.java))
            startActivity(intent)
            return true
        }
        if (itemId == R.id.main_menu_settings) {
            val settingsIntent = Intent(this, SettingsActivity::class.java)
            val extras = Bundle()
            extras.putBinder("profile_service", mServiceWork!!.asBinder())
            settingsIntent.putExtra("extras", extras)
            startActivity(settingsIntent)
            return true
        }
        if (itemId == R.id.main_menu_create_freeze_all_shortcut) {
            val launchIntent: Intent = Intent(DummyActivity.PUBLIC_FREEZE_ALL)
            launchIntent.setComponent(ComponentName(this, DummyActivity::class.java))
            launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            Utility.createLauncherShortcut(
                this,
                launchIntent,
                Icon.createWithResource(this, R.mipmap.ic_freeze),
                "WorkAlcove-freeze-all",
                getString(R.string.freeze_all_shortcut),
            )
            return true
        }
        if (itemId == R.id.main_menu_install_app_to_profile) {
            val workCanInstall = runCatching { mServiceWork?.hasInstallPackagesPermission() == true }.getOrDefault(true)
            if (!workCanInstall) {
                Toast.makeText(this, R.string.install_unknown_apps_required, Toast.LENGTH_LONG).show()
            }
            mSelectApk.launch(arrayOf<String>("application/vnd.android.package-archive"))
            return true
        }
        if (itemId == R.id.main_menu_send_files_to_work) {
            mSelectFilesToSend.launch(arrayOf("*/*"))
            return true
        }
        if (itemId == R.id.main_menu_filter) {
            showFilterDialog()
            return true
        }
        if (itemId == R.id.main_menu_quiet_mode) {
            Toast.makeText(this, R.string.quiet_mode_settings_hint, Toast.LENGTH_LONG).show()
            Utility.openWorkProfileSettings(this)
            return true
        }
        if (itemId == R.id.main_menu_show_all) {
            if (!item.isChecked()) {
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.show_all_warning)
                    .setPositiveButton(
                        R.string.first_run_alert_continue,
                        DialogInterface.OnClickListener { dialog: DialogInterface?, which: Int ->
                            applyShowAllToggle(
                                item,
                            )
                        },
                    ).setNegativeButton(R.string.first_run_alert_cancel, null)
                    .show()
            } else {
                applyShowAllToggle(item)
            }
            return true
        }
        if (itemId == R.id.main_menu_documents_ui) {
            val documentsUiIntent = Intent(Intent.ACTION_VIEW)
            documentsUiIntent.setDataAndType(null, "vnd.android.document/root")
            startActivity(documentsUiIntent)
            return true
        }
        if (itemId == R.id.main_menu_help) {
            HelpDialog().showNow(supportFragmentManager, HelpDialog.TAG)
            return true
        }
        if (itemId == R.id.main_menu_migration) {
            startActivity(Intent(this, MigrationActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    @MainThread
    private fun applyShowAllToggle(item: MenuItem) {
        mShowAll = !item.isChecked()
        item.setChecked(mShowAll)
        mUiViewModel!!.refreshApps(mPager != null && mPager!!.getCurrentItem() == 1)
    }

    private fun showFilterDialog() {
        val filters = AppCapabilityFilter.entries
        val labels =
            arrayOf(
                getString(R.string.filter_all_apps),
                getString(R.string.filter_frozen),
                getString(R.string.filter_suspended),
                getString(R.string.filter_cloned),
                getString(R.string.filter_not_cloned),
                getString(R.string.filter_query_all_packages),
                getString(R.string.filter_manage_external_storage),
                getString(R.string.filter_scoped_storage),
            )
        val current = mUiViewModel!!.appFilter().value ?: AppCapabilityFilter.ALL
        val checkedIndex = filters.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_filter)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                mUiViewModel!!.setAppFilter(filters[which])
                dialog.dismiss()
            }.show()
    }

    private fun onFilesSelectedToSend(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val workService = mServiceWork ?: return
        Thread {
            var copied = 0
            for (uri in uris) {
                val displayName = resolveDisplayName(uri)
                val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
                val proxy = UriForwardProxy(applicationContext, uri)
                val ok = runCatching { workService.sendFileToWorkDownloads(proxy, displayName, mimeType) }.getOrDefault(false)
                if (ok) copied++
            }
            runOnUiThread {
                val msg =
                    if (copied == uris.size) {
                        getString(R.string.send_files_to_work_success, copied)
                    } else {
                        getString(R.string.send_files_to_work_partial, copied, uris.size)
                    }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file_${System.currentTimeMillis()}"
    }

    private fun onApkSelected(uri: Uri?) {
        if (uri == null) return
        val proxy = UriForwardProxy(getApplicationContext(), uri)

        try {
            mServiceWork!!.installApk(
                proxy,
                object : IAppInstallCallback.Stub() {
                    override fun callback(result: Int) {
                        runOnUiThread(
                            Runnable {
                                // The other side will have closed the Fd for us
                                if (result == RESULT_OK) {
                                    Toast
                                        .makeText(
                                            this@MainActivity,
                                            R.string.install_app_to_profile_success,
                                            Toast.LENGTH_LONG,
                                        ).show()
                                }
                            },
                        )
                    }
                },
            )
        } catch (e: RemoteException) {
            // Well, I don't know what to do then
        }
    }

    companion object {
        fun createRestartIntent(context: Context?): Intent = Intent(context, MainActivity::class.java)
    }
}
