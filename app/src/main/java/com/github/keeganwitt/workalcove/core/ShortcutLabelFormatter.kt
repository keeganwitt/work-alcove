package com.github.keeganwitt.workalcove.core

object ShortcutLabelFormatter {
    const val DEFAULT_DYNAMIC_FROZEN_PREFIX: String = "❄ "

    fun formatLabel(
        baseLabel: String,
        configuredPrefix: String,
        dynamicMode: Boolean,
        isFrozen: Boolean,
    ): String {
        val cleanBase = baseLabel.trim()
        if (cleanBase.isEmpty()) return cleanBase
        if (!dynamicMode) {
            if (configuredPrefix.isEmpty()) return cleanBase
            return if (cleanBase.startsWith(configuredPrefix)) cleanBase else "$configuredPrefix$cleanBase"
        }
        val activePrefix = configuredPrefix.ifEmpty { DEFAULT_DYNAMIC_FROZEN_PREFIX }
        return if (isFrozen) {
            if (cleanBase.startsWith(activePrefix)) cleanBase else "$activePrefix$cleanBase"
        } else {
            cleanBase
        }
    }
}
