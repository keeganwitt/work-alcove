package com.github.keeganwitt.workalcove.core

import com.github.keeganwitt.workalcove.util.ApplicationInfoWrapper

enum class AppCapabilityFilter {
    ALL,
    FROZEN,
    SUSPENDED,
    CLONED,
    NOT_CLONED,
    QUERY_ALL_PACKAGES,
    MANAGE_EXTERNAL_STORAGE,
    SCOPED_STORAGE,
    ;

    fun matches(
        app: ApplicationInfoWrapper,
        otherProfilePackages: Set<String> = emptySet(),
    ): Boolean =
        when (this) {
            ALL -> true
            FROZEN -> app.isHidden
            SUSPENDED -> app.isSuspended
            CLONED -> app.packageName in otherProfilePackages
            NOT_CLONED -> app.packageName !in otherProfilePackages
            QUERY_ALL_PACKAGES -> app.hasQueryAllPackages
            MANAGE_EXTERNAL_STORAGE -> app.hasManageExternalStorage
            SCOPED_STORAGE -> app.usesScopedStorage
        }
}
