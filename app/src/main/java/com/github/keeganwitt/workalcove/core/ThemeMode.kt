package com.github.keeganwitt.workalcove.core

object ThemeMode {
    const val SYSTEM: String = "system"
    const val LIGHT: String = "light"
    const val DARK: String = "dark"

    fun normalize(value: String?): String =
        when (value) {
            LIGHT -> LIGHT
            DARK -> DARK
            else -> SYSTEM
        }
}
