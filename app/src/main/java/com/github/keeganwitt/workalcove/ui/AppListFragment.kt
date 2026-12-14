package com.github.keeganwitt.workalcove.ui

import android.app.Activity
import android.content.ComponentName
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.RemoteException
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ActionMode
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout.OnRefreshListener
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.core.CriticalPackages
import com.github.keeganwitt.workalcove.core.ShortcutLabelFormatter
import com.github.keeganwitt.workalcove.services.IAppInstallCallback
import com.github.keeganwitt.workalcove.services.IGetAppsCallback
import com.github.keeganwitt.workalcove.services.ILoadIconCallback
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.services.WorkProfileService
import com.github.keeganwitt.workalcove.ui.AppListAdapter.ActionModeCancelHandler
import com.github.keeganwitt.workalcove.ui.AppListAdapter.ActionModeHandler
import com.github.keeganwitt.workalcove.ui.AppListAdapter.ContextMenuHandler
import com.github.keeganwitt.workalcove.ui.MainUiViewModel.UiEvent
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import com.github.keeganwitt.workalcove.util.SettingsManager
import com.github.keeganwitt.workalcove.util.Utility
import com.github.keeganwitt.workalcove.widgets.WorkProfileWidgetProvider
import java.util.stream.Collectors

class AppListFragment : BaseFragment() {
    private var mService: IWorkProfileService? = null
    private var mIsRemote = false
    private var mRefreshing = false
    private var mDefaultIcon: Drawable? = null
    private var mSelectedApp: ApplicationInfoWrapper? = null

    // Cache of allowed Cross-profile widget providers
    // Only useful if this fragment manages the work profile
    private val mCrossProfileWidgetProviders: MutableSet<String?> = HashSet<String?>()

    // Packages allowed to interact across profiles
    private val mCrossProfilePackages: MutableSet<String?> = HashSet<String?>()

    // Views
    private var mList: RecyclerView? = null
    private var mAdapter: AppListAdapter? = null
    private var mSwipeRefresh: SwipeRefreshLayout? = null
    private var mUiViewModel: MainUiViewModel? = null

    // Variable to store the current action mode object if any
    private var mActionMode: ActionMode? = null
    private var mPromptedCriticalRecovery = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mDefaultIcon = requireActivity().packageManager.defaultActivityIcon
        val service = requireArguments().getBinder("service")
        mService = IWorkProfileService.Stub.asInterface(service)
        mIsRemote = requireArguments().getBoolean("is_remote")
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        mSelectedApp = null
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        val view = inflater.inflate(R.layout.fragment_list, container, false)

        // Save the views
        mList = view.findViewById<RecyclerView?>(R.id.fragment_list_recycler_view)
        mSwipeRefresh = view.findViewById<SwipeRefreshLayout?>(R.id.fragment_swipe_refresh)
        mAdapter = AppListAdapter(checkNotNull(mService), mDefaultIcon)
        mAdapter!!.setContextMenuHandler(
            ContextMenuHandler { info: ApplicationInfoWrapper?, v: View? ->
                mSelectedApp = info
                val popup = PopupMenu(requireContext(), v)
                populateAppMenu(popup.getMenu())
                if (popup.getMenu().size() == 0) {
                    mSelectedApp = null
                    return@ContextMenuHandler
                }
                popup.setOnMenuItemClickListener(
                    PopupMenu.OnMenuItemClickListener { item: MenuItem? ->
                        this.onContextItemSelected(
                            item!!,
                        )
                    },
                )
                popup.setOnDismissListener(
                    PopupMenu.OnDismissListener { ignored: PopupMenu? ->
                        mSelectedApp = null
                    },
                )
                popup.show()
            },
        )
        if (mIsRemote) {
            // Allow multi-select actions if this is in the work profile
            // to allow things like multi-app unfreeze shortcuts
            mAdapter!!.allowMultiSelect()
            mAdapter!!.setActionModeHandler(ActionModeHandler { this.createMultiSelectActionMode() })
            mAdapter!!.setActionModeCancelHandler(
                ActionModeCancelHandler {
                    if (mActionMode != null) {
                        mActionMode!!.finish()
                    }
                },
            )
        }
        val layoutManager = LinearLayoutManager(getActivity())
        val recyclerView = mList!!
        recyclerView.setAdapter(mAdapter)
        recyclerView.setLayoutManager(layoutManager)
        recyclerView.setHasFixedSize(true)

        val locale = resources.configuration.locales[0]
        val scrollbar =
            AppListScrollbar(recyclerView, mAdapter!!) {
                val firstVisible = layoutManager.findFirstVisibleItemPosition()
                val adapterPosition =
                    recyclerView.findViewHolderForLayoutPosition(firstVisible)?.bindingAdapterPosition
                val item = adapterPosition?.let { mAdapter!!.getItem(it) }
                item?.let { scrollbarLabel(it.label, it.packageName, locale) }
            }
        recyclerView.addItemDecoration(scrollbar)
        recyclerView.addOnItemTouchListener(scrollbar)

        mSwipeRefresh!!.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.md_theme_primary),
            ContextCompat.getColor(requireContext(), R.color.md_theme_secondary),
            ContextCompat.getColor(requireContext(), R.color.md_theme_tertiary),
        )
        mSwipeRefresh!!.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(requireContext(), R.color.md_theme_surfaceContainerHigh),
        )
        mSwipeRefresh!!.setOnRefreshListener(OnRefreshListener { this.refresh() })
        return view
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        mUiViewModel =
            ViewModelProvider(requireActivity())[MainUiViewModel::class.java]
        mUiViewModel!!.searchQuery().observe(
            getViewLifecycleOwner(),
            Observer { query: String? ->
                val filter = if (query == null || query.isEmpty()) null else query
                mAdapter!!.setSearchQuery(filter)
            },
        )
        mUiViewModel!!.appFilter().observe(getViewLifecycleOwner()) { filter ->
            mAdapter!!.setCapabilityFilter(filter)
        }
        mUiViewModel!!.otherProfilePackages(mIsRemote).observe(getViewLifecycleOwner()) { otherPkgs ->
            mAdapter!!.setOtherProfilePackages(otherPkgs)
        }
        mUiViewModel!!.events().observe(
            getViewLifecycleOwner(),
            Observer { event: UiEvent? ->
                if (event == null || event.isRemoteProfile != mIsRemote || !event.markHandled()) {
                    return@Observer
                }
                if (event.type() == MainUiViewModel.EventType.REFRESH_APPS) {
                    refresh()
                } else if (event.type() == MainUiViewModel.EventType.CONTEXT_MENU_CLOSED) {
                    mSelectedApp = null
                }
            },
        )
    }

    fun refresh() {
        if (mAdapter == null) return
        if (mRefreshing) return
        if (mAdapter!!.isMultiSelectMode) {
            mSwipeRefresh!!.setRefreshing(false)
            return // Disallow refreshing when we are multi-selecting
        }
        mRefreshing = true
        mSwipeRefresh!!.setRefreshing(true)

        try {
            mService!!.getApps(
                object : IGetAppsCallback.Stub() {
                    override fun callback(entries: MutableList<ApplicationInfoWrapper>?) {
                        val apps = entries.orEmpty()
                        if (mIsRemote) {
                            mCrossProfileWidgetProviders.clear()
                            mCrossProfilePackages.clear()

                            // Update the cross-profile packages / widget providers list
                            try {
                                mCrossProfileWidgetProviders.addAll(mService!!.getCrossProfileWidgetProviders())

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    mCrossProfilePackages.addAll(
                                        mService!!.getCrossProfilePackages(),
                                    )
                                }
                            } catch (ignored: RemoteException) {
                            }
                        }

                        if (mIsRemote) {
                            Utility.deleteMissingApps(
                                LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                                apps,
                            )
                        }
                        runOnUiThread(
                            Runnable {
                                mSwipeRefresh!!.setRefreshing(false)
                                mAdapter!!.setData(apps)
                                mUiViewModel?.setProfilePackages(
                                    mIsRemote,
                                    apps.mapTo(HashSet()) { it.packageName },
                                )
                                if (mIsRemote) {
                                    context?.let { context ->
                                        val frozen = apps.count { it.isHidden }
                                        WorkProfileWidgetProvider.updateStats(context, apps.size - frozen, frozen)
                                        Utility.updatePinnedShortcutLabels(
                                            context,
                                            apps.associate { it.packageName to it.isHidden },
                                        )
                                    }
                                    checkCriticalPackagesRecovery(apps)
                                }
                                mRefreshing = false
                            },
                        )
                    }
                },
                (getActivity() as MainActivity).mShowAll,
            )
        } catch (e: RemoteException) {
            // Just... do nothing for now
        }
    }

    // Enter multi-select mode for work profile
    fun createMultiSelectActionMode(): Boolean {
        mActionMode =
            (getActivity() as AppCompatActivity).startSupportActionMode(
                object :
                    ActionMode.Callback {
                    override fun onCreateActionMode(
                        mode: ActionMode?,
                        menu: Menu,
                    ): Boolean {
                        menu
                            .add(Menu.NONE, MENU_ITEM_BATCH_FREEZE, Menu.NONE, R.string.batch_freeze_selected)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        menu
                            .add(Menu.NONE, MENU_ITEM_BATCH_UNFREEZE, Menu.NONE, R.string.batch_unfreeze_selected)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        menu
                            .add(Menu.NONE, MENU_ITEM_BATCH_UNINSTALL, Menu.NONE, R.string.batch_uninstall_selected)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        menu
                            .add(
                                Menu.NONE,
                                MENU_ITEM_CREATE_UNFREEZE_SHORTCUT,
                                Menu.NONE,
                                R.string.create_unfreeze_shortcut,
                            ).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        return true
                    }

                    override fun onPrepareActionMode(
                        mode: ActionMode,
                        menu: Menu?,
                    ): Boolean {
                        mode.setTitle(R.string.batch_operation)
                        return true
                    }

                    override fun onActionItemClicked(
                        mode: ActionMode,
                        item: MenuItem,
                    ): Boolean {
                        val list = mAdapter!!.selectedItems
                        if (list == null) {
                            return false
                        }

                        when (item.getItemId()) {
                            MENU_ITEM_BATCH_FREEZE -> {
                                val action = {
                                    runCatching {
                                        mService!!.batchFreezeApps(list.map { it.packageName }.toMutableList())
                                    }
                                    Toast
                                        .makeText(
                                            context,
                                            getString(R.string.batch_freeze_done, list.size),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    mode.finish()
                                    refresh()
                                }
                                if (list.any { it.isCritical }) {
                                    confirmCriticalAction(action)
                                } else {
                                    action()
                                }
                                return true
                            }

                            MENU_ITEM_BATCH_UNFREEZE -> {
                                runCatching {
                                    mService!!.batchUnfreezeApps(list.map { it.packageName }.toMutableList())
                                }
                                Toast
                                    .makeText(
                                        context,
                                        getString(R.string.batch_unfreeze_done, list.size),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                mode.finish()
                                refresh()
                                return true
                            }

                            MENU_ITEM_BATCH_UNINSTALL -> {
                                val uninstallable = list.filter { !it.isSystem }
                                if (uninstallable.isEmpty()) {
                                    Toast.makeText(context, R.string.batch_uninstall_none, Toast.LENGTH_SHORT).show()
                                    mode.finish()
                                    return true
                                }
                                mode.finish()
                                uninstallSequentially(uninstallable, 0)
                                return true
                            }

                            MENU_ITEM_CREATE_UNFREEZE_SHORTCUT -> {
                                loadIconAndAddUnfreezeShortcut(list.first(), list)
                                mode.finish()
                                return true
                            }
                        }

                        return false
                    }

                    override fun onDestroyActionMode(mode: ActionMode?) {
                        mActionMode = null
                        mAdapter!!.cancelMultiSelectMode()
                    }
                },
            )
        return true
    }

    private fun populateAppMenu(menu: Menu) {
        if (mSelectedApp == null) return

        if (mIsRemote) {
            if (!mSelectedApp!!.isSystem) {
                menu.add(
                    Menu.NONE,
                    MENU_ITEM_CLONE,
                    Menu.NONE,
                    R.string.clone_to_main_profile,
                )
            }
            // Freezing / Unfreezing is only available in profiles that we can control
            if (mSelectedApp!!.isHidden) {
                menu.add(Menu.NONE, MENU_ITEM_UNFREEZE, Menu.NONE, R.string.unfreeze_app)
                menu.add(Menu.NONE, MENU_ITEM_LAUNCH, Menu.NONE, R.string.unfreeze_and_launch)
            } else {
                menu.add(Menu.NONE, MENU_ITEM_FREEZE, Menu.NONE, R.string.freeze_app_action)
                if (mSelectedApp!!.isSuspended) {
                    menu.add(Menu.NONE, MENU_ITEM_UNSUSPEND, Menu.NONE, R.string.unsuspend_app)
                } else {
                    menu.add(Menu.NONE, MENU_ITEM_SUSPEND, Menu.NONE, R.string.suspend_app)
                }
                menu.add(Menu.NONE, MENU_ITEM_LAUNCH, Menu.NONE, R.string.launch)
            }
            // Cross-profile widget / packages settings is also limited to work profile
            val crossProfileWdiegt =
                menu.add(
                    Menu.NONE,
                    MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET,
                    Menu.NONE,
                    R.string.allow_cross_profile_widgets,
                )
            crossProfileWdiegt.setCheckable(true)
            crossProfileWdiegt.setChecked(
                mCrossProfileWidgetProviders.contains(mSelectedApp!!.packageName),
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val crossProfileInteraction =
                    menu.add(
                        Menu.NONE,
                        MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION,
                        Menu.NONE,
                        R.string.allow_cross_profile_interaction,
                    )
                crossProfileInteraction.setCheckable(true)
                crossProfileInteraction.setChecked(
                    mCrossProfilePackages.contains(mSelectedApp!!.packageName),
                )
            }

            if (!mSelectedApp!!.isHidden) {
                menu.add(
                    Menu.NONE,
                    MENU_ITEM_MANAGE_APP_RESTRICTIONS,
                    Menu.NONE,
                    R.string.manage_app_restrictions,
                )
            }

            // TODO: If we implement God Mode (i.e. Work Alcove as device owner), we should
            // TODO: use two different lists to store auto freeze apps because we'll be
            // TODO: able to freeze apps in main profile.
            val autoFreeze =
                menu.add(Menu.NONE, MENU_ITEM_AUTO_FREEZE, Menu.NONE, R.string.auto_freeze)
            autoFreeze.setCheckable(true)
            autoFreeze.setChecked(
                LocalStorageManager.instance.stringListContains(
                    LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                    mSelectedApp!!.packageName,
                ),
            )
            menu.add(
                Menu.NONE,
                MENU_ITEM_CREATE_UNFREEZE_SHORTCUT,
                Menu.NONE,
                R.string.create_unfreeze_shortcut,
            )
        } else {
            menu.add(Menu.NONE, MENU_ITEM_CLONE, Menu.NONE, R.string.clone_to_work_profile)
        }

        menu.add(Menu.NONE, MENU_ITEM_APP_INFO, Menu.NONE, R.string.open_app_info)

        if (!mSelectedApp!!.isSystem) {
            // We can't uninstall system apps in both cases
            // but we'll be able to "freeze" them
            menu.add(Menu.NONE, MENU_ITEM_UNINSTALL, Menu.NONE, R.string.uninstall_app)
        }
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        if (mSelectedApp == null) return false

        when (item.getItemId()) {
            MENU_ITEM_CLONE -> {
                if (Utility.isMIUI && !mSelectedApp!!.isSystem) {
                    // Cannot clone non-system apps on MIUI
                    // Keep this variable intact when showing the dialog
                    val selectedApp = mSelectedApp
                    MaterialAlertDialogBuilder(requireContext())
                        .setMessage(R.string.miui_cannot_clone)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNegativeButton(
                            R.string.continue_anyway,
                            DialogInterface.OnClickListener { diag: DialogInterface?, button: Int ->
                                installOrUninstall(
                                    selectedApp!!,
                                    true,
                                )
                            },
                        ).show()
                } else {
                    installOrUninstall(mSelectedApp!!, true)
                }
                return true
            }

            MENU_ITEM_UNINSTALL -> {
                installOrUninstall(mSelectedApp!!, false)
                return true
            }

            MENU_ITEM_FREEZE -> {
                val app = mSelectedApp!!
                val freezeAction = {
                    runCatching { mService!!.freezeApp(app) }
                    Toast
                        .makeText(
                            getContext(),
                            getString(R.string.freeze_success, app.label),
                            Toast.LENGTH_SHORT,
                        ).show()
                    refresh()
                }
                if (app.isCritical) {
                    confirmCriticalAction(freezeAction)
                } else {
                    freezeAction()
                }
                return true
            }

            MENU_ITEM_UNFREEZE -> {
                try {
                    mService!!.unfreezeApp(mSelectedApp)
                } catch (e: RemoteException) {
                }
                Toast
                    .makeText(
                        getContext(),
                        getString(R.string.unfreeze_success, mSelectedApp!!.label),
                        Toast.LENGTH_SHORT,
                    ).show()
                refresh()
                return true
            }

            MENU_ITEM_SUSPEND -> {
                val app = mSelectedApp!!
                val suspendAction = {
                    runCatching { mService!!.suspendApp(app) }
                    Toast
                        .makeText(
                            context,
                            getString(R.string.suspend_success, app.label),
                            Toast.LENGTH_SHORT,
                        ).show()
                    refresh()
                }
                if (app.isCritical) {
                    confirmCriticalAction(suspendAction)
                } else {
                    suspendAction()
                }
                return true
            }

            MENU_ITEM_UNSUSPEND -> {
                val app = mSelectedApp!!
                runCatching { mService!!.unsuspendApp(app) }
                Toast
                    .makeText(
                        context,
                        getString(R.string.unsuspend_success, app.label),
                        Toast.LENGTH_SHORT,
                    ).show()
                refresh()
                return true
            }

            MENU_ITEM_APP_INFO -> {
                openAppInfo(mSelectedApp!!)
                return true
            }

            MENU_ITEM_LAUNCH -> {
                // LAUNCH and UNFREEZE_AND_LAUNCH share the same ID
                // because the implementation of UNFREEZE_AND_LAUNCH in DummyActivity
                // will work for both
                val intent: Intent = Intent(DummyActivity.UNFREEZE_AND_LAUNCH)
                intent.setComponent(ComponentName(requireContext(), DummyActivity::class.java))
                intent.putExtra("packageName", mSelectedApp!!.packageName)
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                DummyActivity.registerSameProcessRequest(intent)
                startActivity(intent)
                return true
            }

            MENU_ITEM_CREATE_UNFREEZE_SHORTCUT -> {
                loadIconAndAddUnfreezeShortcut(mSelectedApp!!, null)
                return true
            }

            MENU_ITEM_AUTO_FREEZE -> {
                val orig: Boolean =
                    LocalStorageManager.instance.stringListContains(
                        LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                        mSelectedApp!!.packageName,
                    )

                if (!orig) {
                    LocalStorageManager.instance.appendStringList(
                        LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                        mSelectedApp!!.packageName,
                    )
                } else {
                    LocalStorageManager.instance.removeFromStringList(
                        LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE,
                        mSelectedApp!!.packageName,
                    )
                }
                return true
            }

            MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET -> {
                val newState = !item.isChecked()
                try {
                    if (mService!!.setCrossProfileWidgetProviderEnabled(
                            mSelectedApp!!.packageName,
                            newState,
                        )
                    ) {
                        item.setChecked(newState)

                        // Update the cached list of all cross-profile widget providers
                        if (newState) {
                            mCrossProfileWidgetProviders.add(mSelectedApp!!.packageName)
                        } else {
                            mCrossProfileWidgetProviders.remove(mSelectedApp!!.packageName)
                        }
                    }
                } catch (e: RemoteException) {
                }
                return true
            }

            MENU_ITEM_MANAGE_APP_RESTRICTIONS -> {
                val app = checkNotNull(mSelectedApp)
                showManagedApplicationRestrictions(
                    app.packageName,
                    app.label ?: app.packageName,
                )
                return true
            }

            MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION -> {
                val newState = !item.isChecked()
                if (newState) {
                    mCrossProfilePackages.add(mSelectedApp!!.packageName)
                } else {
                    mCrossProfilePackages.remove(mSelectedApp!!.packageName)
                }
                try {
                    mService!!.setCrossProfilePackages(ArrayList<String?>(mCrossProfilePackages))
                    item.setChecked(newState)
                } catch (ignored: RemoteException) {
                }
                return true
            }
        }

        return super.onContextItemSelected(item)
    }

    private fun showManagedApplicationRestrictions(
        packageName: String,
        appLabel: String,
    ) {
        mSelectedApp = null
        if (getActivity() != null) {
            ManagedRestrictionsDialog.show(
                requireActivity(),
                mService!!,
                packageName,
                appLabel,
                true,
            )
        }
    }

    fun installOrUninstall(
        app: ApplicationInfoWrapper,
        isInstall: Boolean,
    ) {
        mSelectedApp = null
        val callback: IAppInstallCallback.Stub =
            object : IAppInstallCallback.Stub() {
                override fun callback(result: Int) {
                    runOnUiThread(Runnable { installAppCallback(result, app, isInstall) })
                }
            }

        try {
            if (isInstall) {
                (getActivity() as MainActivity)
                    .getOtherService(mIsRemote)
                    ?.installApp(app, callback)
            } else {
                mService!!.uninstallApp(app, callback)
            }
        } catch (e: RemoteException) {
            // TODO: Maybe tell the user?
        }
    }

    fun installAppCallback(
        result: Int,
        app: ApplicationInfoWrapper,
        isInstall: Boolean,
    ) {
        if (result == Activity.RESULT_OK) {
            var message =
                getString(if (isInstall) R.string.clone_success else R.string.uninstall_success)
            message = String.format(message, app.label)
            Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show()
            refresh()
        } else if (result == WorkProfileService.RESULT_CANNOT_INSTALL_SYSTEM_APP) {
            Toast
                .makeText(
                    getContext(),
                    getString(if (isInstall) R.string.clone_fail_system_app else R.string.uninstall_fail_system_app),
                    Toast.LENGTH_SHORT,
                ).show()
        } else if (result == Activity.RESULT_CANCELED) {
            Toast
                .makeText(getContext(), R.string.app_operation_cancelled, Toast.LENGTH_SHORT)
                .show()
        }
    }

    fun loadIconAndAddUnfreezeShortcut(
        app: ApplicationInfoWrapper,
        linkedApps: List<ApplicationInfoWrapper>?,
    ) {
        val ctx = context ?: return
        val defaultBase = app.label ?: app.packageName
        val input =
            EditText(ctx).apply {
                setText(defaultBase)
                setSingleLine(true)
            }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.shortcut_label_dialog_title)
            .setMessage(R.string.shortcut_label_dialog_message)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val customBase = input.text.toString().trim().ifEmpty { defaultBase }
                try {
                    mService!!.loadIcon(
                        app,
                        object : ILoadIconCallback.Stub() {
                            override fun callback(icon: Bitmap?) {
                                runOnUiThread(Runnable { addUnfreezeShortcut(app, linkedApps, icon, customBase) })
                            }
                        },
                    )
                } catch (_: RemoteException) {
                }
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun addUnfreezeShortcut(
        app: ApplicationInfoWrapper,
        linkedApps: List<ApplicationInfoWrapper>?,
        icon: Bitmap?,
        baseLabel: String = app.label ?: app.packageName,
    ) {
        var id = "WorkAlcove-" + app.packageName
        val launchIntent: Intent = Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH)
        launchIntent.setComponent(ComponentName(requireContext(), DummyActivity::class.java))
        launchIntent.putExtra("packageName", app.packageName)
        if (linkedApps != null) {
            val appListStr = linkedApps.joinToString(",") { it.packageName }
            id += appListStr.hashCode()
            launchIntent.putExtra("linkedPackages", appListStr)
        }
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val settings = SettingsManager.instance
        val formattedLabel =
            ShortcutLabelFormatter.formatLabel(
                baseLabel = baseLabel,
                configuredPrefix = settings.shortcutPrefix,
                dynamicMode = settings.dynamicShortcutLabelsEnabled,
                isFrozen = app.isHidden,
            )
        Utility.saveShortcutBaseLabel(requireContext(), id, baseLabel)
        Utility.createLauncherShortcut(
            requireContext(),
            launchIntent,
            Icon.createWithBitmap(icon),
            id,
            formattedLabel,
        )
    }

    private fun confirmCriticalAction(onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.critical_component_warning_title)
            .setMessage(R.string.critical_component_warning_message)
            .setPositiveButton(R.string.first_run_alert_continue) { _, _ -> onConfirm() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun checkCriticalPackagesRecovery(apps: List<ApplicationInfoWrapper>) {
        if (mPromptedCriticalRecovery) return
        val disabledCritical = CriticalPackages.findDisabledCriticalPackages(apps)
        if (disabledCritical.isEmpty()) return
        mPromptedCriticalRecovery = true
        val names = disabledCritical.joinToString(", ") { it.label ?: it.packageName }
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.critical_component_recovery_title)
            .setMessage(getString(R.string.critical_component_recovery_message, names))
            .setPositiveButton(R.string.critical_component_recovery_action) { _, _ ->
                val pkgs = disabledCritical.map { it.packageName }.toMutableList()
                runCatching {
                    mService!!.batchUnfreezeApps(pkgs)
                    mService!!.batchSuspendApps(pkgs, false)
                }
                refresh()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openAppInfo(app: ApplicationInfoWrapper) {
        val ctx = context ?: return
        val launcherApps = ctx.getSystemService(LauncherApps::class.java)
        val targetUser =
            if (mIsRemote) {
                Utility.getManagedProfileUserHandle(ctx)
            } else {
                Process.myUserHandle()
            }
        if (launcherApps != null && targetUser != null) {
            val activityInfo =
                runCatching {
                    launcherApps.getActivityList(app.packageName, targetUser).firstOrNull()
                }.getOrNull()
            if (activityInfo != null) {
                runCatching {
                    launcherApps.startAppDetailsActivity(activityInfo.componentName, targetUser, null, null)
                    return
                }
            }
        }
        runCatching { mService!!.openAppDetails(app.packageName) }
    }

    private fun uninstallSequentially(
        apps: List<ApplicationInfoWrapper>,
        index: Int,
    ) {
        if (index >= apps.size) {
            refresh()
            return
        }
        val app = apps[index]
        val callback =
            object : IAppInstallCallback.Stub() {
                override fun callback(result: Int) {
                    runOnUiThread {
                        if (result == Activity.RESULT_OK) {
                            Toast
                                .makeText(
                                    context,
                                    getString(R.string.uninstall_success, app.label),
                                    Toast.LENGTH_SHORT,
                                ).show()
                        }
                        uninstallSequentially(apps, index + 1)
                    }
                }
            }
        runCatching { mService!!.uninstallApp(app, callback) }
            .onFailure { uninstallSequentially(apps, index + 1) }
    }

    companion object {
        // Menu Items
        private const val MENU_ITEM_CLONE = 10001
        private const val MENU_ITEM_UNINSTALL = 10002
        private const val MENU_ITEM_FREEZE = 10003
        private const val MENU_ITEM_UNFREEZE = 10004
        private const val MENU_ITEM_LAUNCH = 10005
        private const val MENU_ITEM_CREATE_UNFREEZE_SHORTCUT = 10006
        private const val MENU_ITEM_AUTO_FREEZE = 10007
        private const val MENU_ITEM_ALLOW_CROSS_PROFILE_WIDGET = 10008
        private const val MENU_ITEM_ALLOW_CROSS_PROFILE_INTERACTION = 10009
        private const val MENU_ITEM_MANAGE_APP_RESTRICTIONS = 10010
        private const val MENU_ITEM_SUSPEND = 10011
        private const val MENU_ITEM_UNSUSPEND = 10012
        private const val MENU_ITEM_APP_INFO = 10013
        private const val MENU_ITEM_BATCH_FREEZE = 10014
        private const val MENU_ITEM_BATCH_UNFREEZE = 10015
        private const val MENU_ITEM_BATCH_UNINSTALL = 10016

        fun newInstance(
            service: IWorkProfileService,
            isRemote: Boolean,
        ): AppListFragment {
            val fragment = AppListFragment()
            val args = Bundle()
            args.putBinder("service", service.asBinder())
            args.putBoolean("is_remote", isRemote)
            fragment.setArguments(args)
            return fragment
        }
    }
}
