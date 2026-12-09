package com.github.keeganwitt.workalcove.api

import android.app.Activity
import com.github.keeganwitt.workalcove.BuildConfig

object WorkAlcoveApi {
    const val PERMISSION_FREEZE_PACKAGE: String = "${BuildConfig.APPLICATION_ID}.permission.FREEZE_PACKAGE"
    const val PERMISSION_LAUNCH_PACKAGE: String = "${BuildConfig.APPLICATION_ID}.permission.LAUNCH_PACKAGE"
    const val PERMISSION_SUSPEND_PACKAGE: String = "${BuildConfig.APPLICATION_ID}.permission.SUSPEND_PACKAGE"

    const val ACTION_FREEZE: String = "${BuildConfig.APPLICATION_ID}.api.action.FREEZE"
    const val ACTION_UNFREEZE: String = "${BuildConfig.APPLICATION_ID}.api.action.UNFREEZE"
    const val ACTION_LAUNCH: String = "${BuildConfig.APPLICATION_ID}.api.action.LAUNCH"
    const val ACTION_SUSPEND: String = "${BuildConfig.APPLICATION_ID}.api.action.SUSPEND"
    const val ACTION_UNSUSPEND: String = "${BuildConfig.APPLICATION_ID}.api.action.UNSUSPEND"

    const val EXTRA_CALLER_ID: String = "caller"
    const val RESULT_UNVERIFIED_IDENTITY: Int = Activity.RESULT_FIRST_USER

    fun requiredPermissionForAction(action: String?): String? =
        when (action) {
            ACTION_FREEZE, ACTION_UNFREEZE -> PERMISSION_FREEZE_PACKAGE
            ACTION_LAUNCH -> PERMISSION_LAUNCH_PACKAGE
            ACTION_SUSPEND, ACTION_UNSUSPEND -> PERMISSION_SUSPEND_PACKAGE
            else -> null
        }

    fun parsePackagesFromUri(
        scheme: String?,
        schemeSpecificPart: String?,
    ): List<String> {
        val raw = schemeSpecificPart?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return when (scheme) {
            "package" -> listOf(raw)
            "packages" -> raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }
}
