package com.github.keeganwitt.workalcove

import android.content.pm.ApplicationInfo
import com.github.keeganwitt.workalcove.api.WorkAlcoveApi
import com.github.keeganwitt.workalcove.core.AppCapabilityFilter
import com.github.keeganwitt.workalcove.core.CriticalPackages
import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureParityTest {
    @Test
    fun parsePackagesFromUri_handlesSingleAndMultiplePackages() {
        assertEquals(
            listOf("com.example.app"),
            WorkAlcoveApi.parsePackagesFromUri("package", "com.example.app"),
        )
        assertEquals(
            listOf("com.example.one", "com.example.two"),
            WorkAlcoveApi.parsePackagesFromUri("packages", "com.example.one, com.example.two , "),
        )
        assertEquals(
            emptyList<String>(),
            WorkAlcoveApi.parsePackagesFromUri("http", "com.example.app"),
        )
        assertEquals(
            emptyList<String>(),
            WorkAlcoveApi.parsePackagesFromUri("package", "   "),
        )
    }

    @Test
    fun requiredPermissionForAction_mapsAllPublicActions() {
        assertEquals(WorkAlcoveApi.PERMISSION_FREEZE_PACKAGE, WorkAlcoveApi.requiredPermissionForAction(WorkAlcoveApi.ACTION_FREEZE))
        assertEquals(WorkAlcoveApi.PERMISSION_FREEZE_PACKAGE, WorkAlcoveApi.requiredPermissionForAction(WorkAlcoveApi.ACTION_UNFREEZE))
        assertEquals(WorkAlcoveApi.PERMISSION_LAUNCH_PACKAGE, WorkAlcoveApi.requiredPermissionForAction(WorkAlcoveApi.ACTION_LAUNCH))
        assertEquals(WorkAlcoveApi.PERMISSION_SUSPEND_PACKAGE, WorkAlcoveApi.requiredPermissionForAction(WorkAlcoveApi.ACTION_SUSPEND))
        assertEquals(WorkAlcoveApi.PERMISSION_SUSPEND_PACKAGE, WorkAlcoveApi.requiredPermissionForAction(WorkAlcoveApi.ACTION_UNSUSPEND))
        assertNull(WorkAlcoveApi.requiredPermissionForAction("com.example.UNKNOWN"))
    }

    @Test
    fun criticalPackages_identifiesKnownSystemPackagesAndDisabledOnes() {
        assertTrue(CriticalPackages.isCritical("com.android.systemui"))
        assertTrue(CriticalPackages.isCritical("com.android.providers.downloads"))
        assertFalse(CriticalPackages.isCritical("com.example.userapp"))

        val healthy = makeWrapper("com.android.settings", hidden = false, suspended = false, critical = true)
        val frozenCritical = makeWrapper("com.android.systemui", hidden = true, suspended = false, critical = true)
        val suspendedCritical = makeWrapper("com.android.webview", hidden = false, suspended = true, critical = true)
        val frozenUser = makeWrapper("com.example.app", hidden = true, suspended = false, critical = false)

        val disabled = CriticalPackages.findDisabledCriticalPackages(listOf(healthy, frozenCritical, suspendedCritical, frozenUser))
        assertEquals(listOf("com.android.systemui", "com.android.webview"), disabled.map { it.packageName })
    }

    @Test
    fun appCapabilityFilter_matchesExpectedFlags() {
        val normal = makeWrapper("com.example.normal", targetSdk = 34)
        val frozen = makeWrapper("com.example.frozen", hidden = true, targetSdk = 34)
        val suspended = makeWrapper("com.example.suspended", suspended = true, targetSdk = 34)
        val queryAll = makeWrapper("com.example.query", queryAll = true, targetSdk = 34)
        val allFiles = makeWrapper("com.example.files", manageStorage = true, targetSdk = 34)
        val legacy = makeWrapper("com.example.legacy", targetSdk = 28)

        assertTrue(AppCapabilityFilter.ALL.matches(normal))
        assertTrue(AppCapabilityFilter.FROZEN.matches(frozen))
        assertFalse(AppCapabilityFilter.FROZEN.matches(normal))
        assertTrue(AppCapabilityFilter.SUSPENDED.matches(suspended))
        assertFalse(AppCapabilityFilter.SUSPENDED.matches(normal))
        val otherProfile = setOf("com.example.normal")
        assertTrue(AppCapabilityFilter.CLONED.matches(normal, otherProfile))
        assertFalse(AppCapabilityFilter.CLONED.matches(frozen, otherProfile))
        assertFalse(AppCapabilityFilter.NOT_CLONED.matches(normal, otherProfile))
        assertTrue(AppCapabilityFilter.NOT_CLONED.matches(frozen, otherProfile))
        assertTrue(AppCapabilityFilter.QUERY_ALL_PACKAGES.matches(queryAll))
        assertFalse(AppCapabilityFilter.QUERY_ALL_PACKAGES.matches(normal))
        assertTrue(AppCapabilityFilter.MANAGE_EXTERNAL_STORAGE.matches(allFiles))
        assertFalse(AppCapabilityFilter.MANAGE_EXTERNAL_STORAGE.matches(normal))
        assertTrue(AppCapabilityFilter.SCOPED_STORAGE.matches(normal))
        assertFalse(AppCapabilityFilter.SCOPED_STORAGE.matches(allFiles))
        assertFalse(AppCapabilityFilter.SCOPED_STORAGE.matches(legacy))
    }

    private fun makeWrapper(
        pkg: String,
        hidden: Boolean = false,
        suspended: Boolean = false,
        queryAll: Boolean = false,
        manageStorage: Boolean = false,
        critical: Boolean = false,
        targetSdk: Int = 34,
    ): ApplicationInfoWrapper {
        val info =
            ApplicationInfo().apply {
                packageName = pkg
                targetSdkVersion = targetSdk
                enabled = true
            }
        return ApplicationInfoWrapper(info)
            .setHidden(hidden)
            .setSuspended(suspended)
            .setCapabilities(queryAll, manageStorage, critical)
    }
}
