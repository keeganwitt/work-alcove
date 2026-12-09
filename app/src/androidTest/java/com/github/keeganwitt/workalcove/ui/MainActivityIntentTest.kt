package com.github.keeganwitt.workalcove.ui

import android.content.ComponentName
import android.content.Intent
import androidx.test.InstrumentationRegistry
import androidx.test.runner.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityIntentTest {
    @Test
    fun appHasOneLauncherEntryAndOffersNoHomeScreen() {
        val context = InstrumentationRegistry.getTargetContext()
        val appIntent = Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        val launcherEntries =
            context.packageManager.queryIntentActivities(
                Intent(appIntent).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            )
        val homeEntries =
            context.packageManager.queryIntentActivities(
                Intent(appIntent).addCategory(Intent.CATEGORY_HOME),
                0,
            )

        assertEquals(1, launcherEntries.size)
        assertTrue(homeEntries.isEmpty())
    }

    @Test
    fun restartIntentIsExplicitAndContainsNoForwardedInput() {
        val context = InstrumentationRegistry.getTargetContext()
        val restartIntent = MainActivity.createRestartIntent(context)

        assertEquals(ComponentName(context, MainActivity::class.java), restartIntent.component)
        assertNull(restartIntent.action)
        assertNull(restartIntent.data)
        assertFalse(restartIntent.hasExtra("untrusted"))
    }
}
