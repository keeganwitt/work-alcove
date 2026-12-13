package com.github.keeganwitt.workalcove

import com.github.keeganwitt.workalcove.core.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeModeTest {
    @Test
    fun normalize_acceptsKnownModesAndFallsBackToSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize(ThemeMode.SYSTEM))
        assertEquals(ThemeMode.LIGHT, ThemeMode.normalize(ThemeMode.LIGHT))
        assertEquals(ThemeMode.DARK, ThemeMode.normalize(ThemeMode.DARK))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize("purple"))
    }
}
