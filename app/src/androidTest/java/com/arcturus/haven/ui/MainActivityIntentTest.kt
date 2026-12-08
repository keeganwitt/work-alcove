package com.arcturus.haven.ui

import android.content.ComponentName
import androidx.test.InstrumentationRegistry
import androidx.test.runner.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityIntentTest {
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
