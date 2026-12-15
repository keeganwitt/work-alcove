package com.github.keeganwitt.workalcove.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatDialogFragment
import com.github.keeganwitt.workalcove.R
import com.github.keeganwitt.workalcove.services.IWorkProfileService
import com.github.keeganwitt.workalcove.util.Utility
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal data class FileShuttlePermissionStatus(
    val personalFiles: Boolean,
    val workFiles: Boolean?,
    val personalOverlay: Boolean,
    val workOverlay: Boolean?,
) {
    val complete: Boolean
        get() = personalFiles && workFiles == true && personalOverlay && workOverlay == true

    companion object {
        @RequiresApi(Build.VERSION_CODES.R)
        fun read(
            context: Context,
            workService: IWorkProfileService?,
        ): FileShuttlePermissionStatus =
            FileShuttlePermissionStatus(
                personalFiles = Utility.checkAllFileAccessPermission(),
                workFiles = readWorkGrant(workService, IWorkProfileService::hasAllFileAccessPermission),
                personalOverlay = Utility.checkSystemAlertPermission(context),
                workOverlay = readWorkGrant(workService, IWorkProfileService::hasSystemAlertPermission),
            )

        private fun readWorkGrant(
            service: IWorkProfileService?,
            check: (IWorkProfileService) -> Boolean,
        ): Boolean? =
            try {
                service?.let(check)
            } catch (_: RemoteException) {
                null
            }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
class FileShuttleSetupDialog : AppCompatDialogFragment() {
    private lateinit var content: View

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        @Suppress("InflateParams")
        content = layoutInflater.inflate(R.layout.dialog_file_shuttle_setup, null)
        content.findViewById<MaterialButton>(R.id.file_shuttle_files_settings).setOnClickListener {
            openSettings(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
        content.findViewById<MaterialButton>(R.id.file_shuttle_overlay_settings).setOnClickListener {
            openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.file_shuttle_setup_title)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    override fun onResume() {
        super.onResume()
        val settings = requireParentFragment() as SettingsFragment
        val grants = settings.fileShuttlePermissionStatus()
        if (grants.complete) {
            settings.onFileShuttleSetupComplete()
            dismiss()
            return
        }

        val filesStatus = content.findViewById<TextView>(R.id.file_shuttle_files_status)
        filesStatus.text = permissionStatus(grants.personalFiles, grants.workFiles)
        content.findViewById<MaterialButton>(R.id.file_shuttle_files_settings).isEnabled =
            !grants.personalFiles || grants.workFiles != true

        val overlayStatus = content.findViewById<TextView>(R.id.file_shuttle_overlay_status)
        overlayStatus.text = permissionStatus(grants.personalOverlay, grants.workOverlay)
        content.findViewById<MaterialButton>(R.id.file_shuttle_overlay_settings).isEnabled =
            !grants.personalOverlay || grants.workOverlay != true
    }

    private fun permissionStatus(
        personal: Boolean,
        work: Boolean?,
    ): String = getString(R.string.file_shuttle_setup_profile_status, grantLabel(personal), grantLabel(work))

    private fun grantLabel(value: Boolean?): String =
        getString(
            when (value) {
                true -> R.string.file_shuttle_setup_granted
                false -> R.string.file_shuttle_setup_needed
                null -> R.string.file_shuttle_setup_unavailable
            },
        )

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.file_shuttle_setup_settings_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
}
