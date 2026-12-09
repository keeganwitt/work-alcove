package com.github.keeganwitt.workalcove.receivers

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class WorkAlcoveDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(
        context: Context,
        intent: Intent,
    ) {
        super.onProfileProvisioningComplete(context, intent)
        // After Oreo, FinalizeActivity handles ACTION_PROVISIONING_SUCCESSFUL directly.
    }
}
