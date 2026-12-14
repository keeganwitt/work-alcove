package com.github.keeganwitt.workalcove.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.pm.PackageInstaller
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DummyActivityTest {
    @Test
    fun mapPackageInstallerStatusToResult_mapsSuccessToResultOk() {
        assertEquals(
            Activity.RESULT_OK,
            DummyActivity.mapPackageInstallerStatusToResult(PackageInstaller.STATUS_SUCCESS),
        )
    }

    @Test
    fun mapPackageInstallerStatusToResult_mapsFailuresAndAbortsToCanceled() {
        val failureStatuses =
            listOf(
                PackageInstaller.STATUS_FAILURE,
                PackageInstaller.STATUS_FAILURE_ABORTED,
                PackageInstaller.STATUS_FAILURE_BLOCKED,
            )
        for (status in failureStatuses) {
            assertEquals(Activity.RESULT_CANCELED, DummyActivity.mapPackageInstallerStatusToResult(status))
        }
    }

    @Test
    fun buildPendingIntentFlags_addsMutableFlagOnAndroidSAndAbove() {
        val sFlags = DummyActivity.buildPendingIntentFlags(Build.VERSION_CODES.S)
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE, sFlags)

        val preSFlags = DummyActivity.buildPendingIntentFlags(Build.VERSION_CODES.R)
        assertEquals(PendingIntent.FLAG_UPDATE_CURRENT, preSFlags)
        assertNotEquals(0, sFlags and PendingIntent.FLAG_MUTABLE)
    }
}
