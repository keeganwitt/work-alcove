package com.github.keeganwitt.workalcove.util

import android.app.Activity
import android.content.pm.PackageInstaller
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.github.keeganwitt.workalcove.R
import kotlin.math.max
import kotlin.math.min

class InstallationProgressListener(
    private val mActivity: Activity,
    private val mPi: PackageInstaller,
    private val mSessionId: Int,
) : PackageInstaller.SessionCallback() {
    private val mDialog: AlertDialog
    private val mProgress: LinearProgressIndicator

    // Create a listener from an activity, and show a progress dialog for the sessionId
    // Only cares about the one sessionId provided here.
    // The caller is responsible for registering the callback;
    // however, this class will remove itself once the session has been finished.
    init {
        val layout =
            LayoutInflater
                .from(mActivity)
                .inflate(
                    R.layout.progress_dialog,
                    mActivity.getWindow().getDecorView() as ViewGroup,
                    false,
                ) as ViewGroup
        mProgress = layout.findViewById<LinearProgressIndicator>(R.id.progress)

        mDialog =
            MaterialAlertDialogBuilder(mActivity)
                .setCancelable(false)
                .setTitle(R.string.app_installing)
                .setView(layout)
                .create()
        mDialog.show()
    }

    override fun onCreated(sessionId: Int) {
    }

    override fun onBadgingChanged(sessionId: Int) {
    }

    override fun onActiveChanged(
        sessionId: Int,
        active: Boolean,
    ) {
    }

    override fun onProgressChanged(
        sessionId: Int,
        progress: Float,
    ) {
        if (sessionId != mSessionId) {
            return
        }

        val progressPercent = max(0, min(100, (progress * 100).toInt()))
        mActivity.runOnUiThread(Runnable { mProgress.setProgressCompat(progressPercent, true) })
    }

    override fun onFinished(
        sessionId: Int,
        success: Boolean,
    ) {
        if (sessionId != mSessionId) {
            return
        }

        mActivity.runOnUiThread(
            Runnable {
                if (mDialog.isShowing()) {
                    mDialog.dismiss()
                }
            },
        )
        mPi.unregisterSessionCallback(this)
    }
}
