package com.github.keeganwitt.workalcove.ui

import android.content.Intent
import androidx.test.runner.AndroidJUnit4
import com.github.keeganwitt.workalcove.util.AuthenticationUtility
import com.github.keeganwitt.workalcove.util.LocalStorageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class CrossProfileAuthenticationTest {
    @Test
    fun persistedHexKeySignsTheSameIntentPayload() {
        val storage = LocalStorageManager.instance
        val keyPreference = LocalStorageManager.PREF_AUTH_KEY
        val savedKey = storage.getString(keyPreference)
        val key = ByteArray(32) { (0xA0 + it).toByte() }

        try {
            storage.setString(keyPreference, key.toHex())
            val action = "com.github.keeganwitt.workalcove.test.AUTH"
            val intent = Intent(action)
            AuthenticationUtility.signIntent(intent)

            val actionBytes = action.toByteArray(Charsets.UTF_8)
            val nonceBytes = checkNotNull(intent.getStringExtra("nonce")).toByteArray(Charsets.UTF_8)
            val payload =
                ByteBuffer
                    .allocate(Int.SIZE_BYTES * 2 + Long.SIZE_BYTES + actionBytes.size + nonceBytes.size)
                    .putInt(actionBytes.size)
                    .put(actionBytes)
                    .putLong(intent.getLongExtra("timestamp", 0))
                    .putInt(nonceBytes.size)
                    .put(nonceBytes)
                    .array()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))

            assertEquals(mac.doFinal(payload).toHex(), intent.getStringExtra("signature"))
        } finally {
            storage.setString(keyPreference, savedKey)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { String.format(Locale.ROOT, "%02X", it) }
}
