package com.github.keeganwitt.workalcove.util

import android.content.Intent
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.InvalidKeyException
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Date
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.ByteArray
import kotlin.CharArray
import kotlin.Exception
import kotlin.NumberFormatException
import kotlin.RuntimeException
import kotlin.collections.dropLastWhile
import kotlin.collections.indices
import kotlin.collections.remove
import kotlin.collections.toTypedArray

// Opening access to actions across the profile boundary poses a security risk.
// The risk is that other applications might also be able to start our activities
// through system's IntentForwarderActivity
// That activity runs in the system process, thus normal limitations like "permissions"
// and "exported" will not work.
// This class adds a timestamp and a signature to our own Intents sent through the boundary.
// The exported activity is separately protected by a signature-level permission; this HMAC
// is defense in depth and must never be used as the sole authorization mechanism.
object AuthenticationUtility {
    @Synchronized
    fun signIntent(intent: Intent) {
        var key: String? =
            LocalStorageManager.instance.getString(
                LocalStorageManager.PREF_AUTH_KEY,
            )
        if (!isValidKey(key)) {
            // Generate the key if we don't have one yet
            try {
                val keyGen = KeyGenerator.getInstance("HmacSHA256")
                keyGen.init(256)
                key = bytesToHex(keyGen.generateKey().getEncoded())
            } catch (e: NoSuchAlgorithmException) {
                throw RuntimeException("WTF?")
            }

            LocalStorageManager.instance.setString(
                LocalStorageManager.PREF_AUTH_KEY,
                key,
            )

            // If this is the first time, we just send the key to the other side
            intent.putExtra("auth_key", key)
        } else {
            val timestamp = Date().getTime()
            val nonce = UUID.randomUUID().toString()
            intent.putExtra("timestamp", timestamp)
            intent.putExtra("nonce", nonce)
            intent.putExtra(
                "signature",
                AuthenticationUtility.sign(key!!, intent.getAction(), timestamp, nonce),
            )
        }
    }

    @Synchronized
    fun checkIntent(intent: Intent): Boolean {
        val key: String? =
            LocalStorageManager.instance.getString(
                LocalStorageManager.PREF_AUTH_KEY,
            )
        if (!isValidKey(key)) {
            // The activity's signature-level permission authenticates the sender during
            // bootstrap. Never accept malformed or missing keys into persistent storage.
            val receivedKey = intent.getStringExtra("auth_key")
            if (isValidKey(receivedKey)) {
                LocalStorageManager.instance.setString(
                    LocalStorageManager.PREF_AUTH_KEY,
                    receivedKey,
                )
                return true
            } else {
                return false
            }
        } else {
            val timestamp = Date().getTime()
            val intentTimestamp = intent.getLongExtra("timestamp", 0)
            val age = timestamp - intentTimestamp
            if (age < 0 || age > 30 * 1000) return false

            val nonce = intent.getStringExtra("nonce")
            if (nonce == null || nonce.length > 128) return false

            val expected =
                AuthenticationUtility.sign(key!!, intent.getAction(), intentTimestamp, nonce)
            val received = intent.getStringExtra("signature")
            val valid =
                received != null &&
                    MessageDigest.isEqual(
                        expected.toByteArray(StandardCharsets.UTF_8),
                        received.toByteArray(StandardCharsets.UTF_8),
                    )
            return valid && consumeNonce(nonce, timestamp)
        }
    }

    @Synchronized
    fun reset() {
        LocalStorageManager.instance
            .remove(LocalStorageManager.PREF_AUTH_KEY)
        LocalStorageManager.instance
            .remove(LocalStorageManager.PREF_AUTH_NONCES)
    }

    private fun sign(
        hexKey: String,
        action: String?,
        timestamp: Long,
        nonce: String?,
    ): String {
        try {
            val keySpec = SecretKeySpec(hexStringToByteArray(hexKey), "HmacSHA256")
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(keySpec)
            val actionBytes =
                if (action == null) {
                    ByteArray(0)
                } else {
                    action.toByteArray(
                        StandardCharsets.UTF_8,
                    )
                }
            val nonceBytes =
                if (nonce == null) ByteArray(0) else nonce.toByteArray(StandardCharsets.UTF_8)
            val buffer =
                ByteBuffer.allocate(4 + actionBytes.size + Long.SIZE_BYTES + 4 + nonceBytes.size)
            buffer.putInt(actionBytes.size)
            buffer.put(actionBytes)
            buffer.putLong(timestamp)
            buffer.putInt(nonceBytes.size)
            buffer.put(nonceBytes)
            return bytesToHex(mac.doFinal(buffer.array()))
        } catch (e: NoSuchAlgorithmException) {
            throw RuntimeException("WTF?")
        } catch (e: InvalidKeyException) {
            throw RuntimeException("WTF?")
        }
    }

    private val hexArray = "0123456789ABCDEF".toCharArray()

    private fun isValidKey(key: String?): Boolean = key != null && key.length == 64 && key.matches("[0-9A-Fa-f]{64}".toRegex())

    private fun consumeNonce(
        nonce: String?,
        now: Long,
    ): Boolean {
        val stored: String? =
            LocalStorageManager.instance.getString(
                LocalStorageManager.PREF_AUTH_NONCES,
            )
        val retained = StringBuilder()
        var alreadySeen = false
        if (stored != null && !stored.isEmpty()) {
            for (entry in stored
                .split(",".toRegex())
                .dropLastWhile { it.isEmpty() }
                .toTypedArray()) {
                val separator = entry.lastIndexOf(':')
                if (separator <= 0) continue
                val savedNonce = entry.substring(0, separator)
                try {
                    val savedAt = entry.substring(separator + 1).toLong()
                    if (now - savedAt <= 30 * 1000) {
                        if (savedNonce == nonce) alreadySeen = true
                        if (retained.length > 0) retained.append(',')
                        retained.append(entry)
                    }
                } catch (ignored: NumberFormatException) {
                    // Discard malformed cache entries.
                }
            }
        }
        if (alreadySeen) return false
        if (retained.length > 0) retained.append(',')
        retained.append(nonce).append(':').append(now)
        LocalStorageManager.instance.setString(
            LocalStorageManager.PREF_AUTH_NONCES,
            retained.toString(),
        )
        return true
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        for (j in bytes.indices) {
            val v = bytes[j].toInt() and 0xFF
            hexChars[j * 2] = hexArray[v ushr 4]
            hexChars[j * 2 + 1] = hexArray[v and 0x0F]
        }
        return String(hexChars)
    }

    private fun hexStringToByteArray(s: String): ByteArray? {
        try {
            val len = s.length
            if (len > 1) {
                val data = ByteArray(len / 2)
                var i = 0
                while (i < len) {
                    val high = s[i].digitToInt(16)
                    val low = s[i + 1].digitToInt(16)
                    data[i / 2] = ((high shl 4) or low).toByte()
                    i += 2
                }
                return data
            } else {
                return null
            }
        } catch (e: Exception) {
            throw RuntimeException(e)
        }
    }
}
