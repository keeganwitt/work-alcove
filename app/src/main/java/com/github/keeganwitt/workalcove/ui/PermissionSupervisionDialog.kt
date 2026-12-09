package com.github.keeganwitt.workalcove.ui

import android.Manifest
import android.content.Context
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.services.IWorkProfileService

object PermissionSupervisionDialog {
    private data class SupervisedPermission(
        val permission: String,
        val titleRes: Int,
    )

    private val PERMISSIONS =
        listOf(
            SupervisedPermission(Manifest.permission.READ_PHONE_STATE, R.string.perm_supervision_phone_state),
            SupervisedPermission(Manifest.permission.READ_SMS, R.string.perm_supervision_read_sms),
            SupervisedPermission(Manifest.permission.ACCESS_FINE_LOCATION, R.string.perm_supervision_location),
            SupervisedPermission(Manifest.permission.READ_EXTERNAL_STORAGE, R.string.perm_supervision_storage),
        )

    fun showCategoryPicker(
        context: Context,
        workService: IWorkProfileService,
    ) {
        val titles = PERMISSIONS.map { context.getString(it.titleRes) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_permission_supervision)
            .setItems(titles) { _, which ->
                showAppListForPermission(context, workService, PERMISSIONS[which])
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showAppListForPermission(
        context: Context,
        workService: IWorkProfileService,
        target: SupervisedPermission,
    ) {
        val bundle =
            runCatching { workService.getPermissionSupervisionApps(target.permission) }.getOrNull()
        if (bundle == null) {
            Toast.makeText(context, R.string.perm_supervision_load_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val pkgs = bundle.getStringArrayList("packageNames").orEmpty()
        val labels = bundle.getStringArrayList("labels").orEmpty()
        val isSystem = bundle.getBooleanArray("isSystem") ?: BooleanArray(pkgs.size)
        val isDenied = bundle.getBooleanArray("isDenied") ?: BooleanArray(pkgs.size)
        val isGranted = bundle.getBooleanArray("isGranted") ?: BooleanArray(pkgs.size)

        if (pkgs.isEmpty()) {
            MaterialAlertDialogBuilder(context)
                .setTitle(target.titleRes)
                .setMessage(R.string.perm_supervision_no_apps)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }

        val displayItems =
            pkgs.indices
                .map { i ->
                    val prefix = if (isSystem[i]) context.getString(R.string.perm_supervision_system_prefix) + " " else ""
                    val suffix = if (isGranted[i]) " " + context.getString(R.string.perm_supervision_granted_suffix) else ""
                    "$prefix${labels[i]}$suffix"
                }.toTypedArray()
        val checked = isDenied.copyOf()

        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.perm_supervision_dialog_title, context.getString(target.titleRes)))
            .setMultiChoiceItems(displayItems, checked) { _, which, isChecked ->
                val ok =
                    runCatching {
                        workService.setAppPermissionDenied(pkgs[which], target.permission, isChecked)
                    }.getOrDefault(false)
                if (!ok) {
                    checked[which] = !isChecked
                    Toast.makeText(context, R.string.perm_supervision_update_failed, Toast.LENGTH_SHORT).show()
                }
            }.setNeutralButton(R.string.perm_supervision_batch_revoke) { _, _ ->
                confirmBatchRevoke(context, workService, target)
            }.setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmBatchRevoke(
        context: Context,
        workService: IWorkProfileService,
        target: SupervisedPermission,
    ) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.perm_supervision_batch_revoke)
            .setMessage(R.string.perm_supervision_batch_revoke_confirm)
            .setPositiveButton(R.string.first_run_alert_continue) { _, _ ->
                val revoked =
                    runCatching {
                        workService.batchRevokePermissionForUserApps(target.permission)
                    }.getOrDefault(0)
                Toast
                    .makeText(
                        context,
                        context.getString(R.string.perm_supervision_batch_revoked_count, revoked),
                        Toast.LENGTH_SHORT,
                    ).show()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
