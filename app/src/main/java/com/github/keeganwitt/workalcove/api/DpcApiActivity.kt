package com.github.keeganwitt.workalcove.api

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.github.keeganwitt.workalcove.ui.DummyActivity
import com.github.keeganwitt.workalcove.util.Utility

class DpcApiActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = intent
        val action = req?.action
        val requiredPerm = WorkAlcoveApi.requiredPermissionForAction(action)
        if (requiredPerm == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val callerPackage = resolveCallerPackage(req)
        if (callerPackage.isNullOrBlank() ||
            packageManager.checkPermission(requiredPerm, callerPackage) != PackageManager.PERMISSION_GRANTED
        ) {
            setResult(WorkAlcoveApi.RESULT_UNVERIFIED_IDENTITY)
            finish()
            return
        }

        val data = req.data
        val packages = WorkAlcoveApi.parsePackagesFromUri(data?.scheme, data?.schemeSpecificPart)
        if (packages.isEmpty()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val dispatched =
            runCatching {
                when (action) {
                    WorkAlcoveApi.ACTION_FREEZE -> dispatchPackagesAction(DummyActivity.FREEZE_PACKAGES, packages)
                    WorkAlcoveApi.ACTION_UNFREEZE -> dispatchPackagesAction(DummyActivity.UNFREEZE_PACKAGES, packages)
                    WorkAlcoveApi.ACTION_SUSPEND -> dispatchPackagesAction(DummyActivity.SUSPEND_PACKAGES, packages)
                    WorkAlcoveApi.ACTION_UNSUSPEND -> dispatchPackagesAction(DummyActivity.UNSUSPEND_PACKAGES, packages)
                    WorkAlcoveApi.ACTION_LAUNCH -> dispatchLaunchAction(packages.first())
                }
                true
            }.getOrDefault(false)

        setResult(if (dispatched) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    private fun resolveCallerPackage(req: Intent): String? {
        callingPackage?.takeIf { it.isNotBlank() }?.let { return it }
        val callerPi =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                req.getParcelableExtra(WorkAlcoveApi.EXTRA_CALLER_ID, PendingIntent::class.java)
            } else {
                @Suppress("deprecation")
                req.getParcelableExtra(WorkAlcoveApi.EXTRA_CALLER_ID)
            }
        return callerPi?.creatorPackage
    }

    private fun dispatchPackagesAction(
        dummyAction: String,
        packages: List<String>,
    ) {
        val forward = Intent(dummyAction)
        Utility.transferIntentToProfile(this, forward)
        forward.putExtra("packages", packages.toTypedArray())
        startActivity(forward)
    }

    private fun dispatchLaunchAction(packageName: String) {
        val forward = Intent(DummyActivity.UNFREEZE_AND_LAUNCH)
        Utility.transferIntentToProfile(this, forward)
        forward.putExtra("packageName", packageName)
        startActivity(forward)
    }
}
