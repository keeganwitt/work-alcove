package com.github.keeganwitt.workalcove.core

import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper

object CriticalPackages {
    private val CRITICAL_PACKAGE_NAMES: Set<String> =
        setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.providers.settings",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.android.providers.downloads",
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.externalstorage",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.keychain",
            "com.android.webview",
            "com.google.android.webview",
            "com.android.shell",
            "com.android.phone",
            "com.android.inputmethod.latin",
        )

    fun isCritical(packageName: String): Boolean = packageName in CRITICAL_PACKAGE_NAMES

    fun findDisabledCriticalPackages(apps: List<ApplicationInfoWrapper>): List<ApplicationInfoWrapper> =
        apps.filter { it.isCritical && (it.isHidden || it.isSuspended || !it.enabled) }
}
