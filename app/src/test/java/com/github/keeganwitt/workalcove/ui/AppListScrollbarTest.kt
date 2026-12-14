package com.github.keeganwitt.workalcove.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppListScrollbarTest {
    @Test
    fun usesUppercasedInitialOfLabel() {
        assertEquals("C", scrollbarLabel("chrome", "com.android.chrome", Locale.US))
        assertEquals("7", scrollbarLabel("7-Zip", "org.sevenzip", Locale.US))
    }

    @Test
    fun trimsLeadingWhitespaceAndFallsBackToPackageName() {
        assertEquals("W", scrollbarLabel("  Work Alcove", "com.example.app", Locale.US))
        assertEquals("C", scrollbarLabel("   ", "com.android.chrome", Locale.US))
        assertEquals("C", scrollbarLabel(null, "com.android.chrome", Locale.US))
    }

    @Test
    fun returnsHashForSymbolsOrEmpty() {
        assertEquals("#", scrollbarLabel("!Important", "com.example.app", Locale.US))
        assertEquals("#", scrollbarLabel("", "", Locale.US))
    }

    @Test
    fun respectsLocaleForUppercasing() {
        assertEquals("İ", scrollbarLabel("istanbul", "com.example.app", Locale.forLanguageTag("tr")))
    }
}
