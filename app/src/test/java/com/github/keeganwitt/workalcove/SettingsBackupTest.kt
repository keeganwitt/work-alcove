package com.github.keeganwitt.workalcove

import com.github.keeganwitt.workalcove.core.SettingsBackup
import com.github.keeganwitt.workalcove.core.SettingsSnapshot
import com.github.keeganwitt.workalcove.core.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsBackupTest {
    @Test
    fun roundTrip_preservesAllSettingsAndEscapesSpecialCharacters() {
        val original =
            SettingsSnapshot(
                crossProfileFileChooser = true,
                crossProfilePicker = true,
                blockContactsSearching = true,
                paymentStub = false,
                autoFreezeService = true,
                autoFreezeDelay = 120,
                skipForeground = true,
                appWatcher = true,
                profileWatcher = true,
                adbSecure = true,
                blockUsbFileTransfer = false,
                securityConfirmation = true,
                workProfileName = "Work \"Alcove\" \uD83D\uDE80",
                shortcutPrefix = "Line 1\n\"Quoted\" \\ path",
                imageCaptureProvider = "com.example.cam/.CaptureActivity",
                themeMode = ThemeMode.DARK,
                autoFreezePackages = listOf("com.example.a", "com.example.b"),
            )

        val json = SettingsBackup.toJson(original)
        assertFalse(json.contains("auth_key"))
        assertFalse(json.contains("auth_nonces"))

        val restored = SettingsBackup.fromJson(json)
        assertEquals(original, restored)
    }

    @Test
    fun fromJson_defaultsMissingFieldsAndDeduplicatesPackages() {
        val minimal = """{"schemaVersion": 1, "autoFreezePackages": ["com.a", " ", "com.a", "com.b"]}"""
        val restored = SettingsBackup.fromJson(minimal)
        assertEquals(1, restored.schemaVersion)
        assertEquals(listOf("com.a", "com.b"), restored.autoFreezePackages)
        assertFalse(restored.adbSecure)
        assertEquals(0, restored.autoFreezeDelay)
        assertEquals(ThemeMode.SYSTEM, restored.themeMode)
    }

    @Test
    fun fromJson_rejectsInvalidOrUnsupportedSchema() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.fromJson("""{"schemaVersion": 99}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.fromJson("""not valid json""")
        }
    }
}
