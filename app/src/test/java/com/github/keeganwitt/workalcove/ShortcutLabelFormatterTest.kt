package com.github.keeganwitt.workalcove

import com.github.keeganwitt.workalcove.core.ShortcutLabelFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortcutLabelFormatterTest {
    @Test
    fun staticMode_appliesPrefixWithoutDuplicating() {
        assertEquals("Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "", dynamicMode = false, isFrozen = false))
        assertEquals("Work Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "Work ", dynamicMode = false, isFrozen = false))
        assertEquals("Work Chrome", ShortcutLabelFormatter.formatLabel("Work Chrome", "Work ", dynamicMode = false, isFrozen = true))
    }

    @Test
    fun dynamicMode_togglesPrefixByFrozenState() {
        assertEquals("❄ Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "", dynamicMode = true, isFrozen = true))
        assertEquals("Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "", dynamicMode = true, isFrozen = false))
        assertEquals("[Z] Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "[Z] ", dynamicMode = true, isFrozen = true))
        assertEquals("Chrome", ShortcutLabelFormatter.formatLabel("Chrome", "[Z] ", dynamicMode = true, isFrozen = false))
    }
}
