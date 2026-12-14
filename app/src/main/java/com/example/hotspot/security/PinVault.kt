package com.example.hotspot.security

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2 PIN verifier; never stores the clear-text PIN and applies a short retry lockout. */
class PinVault(context: Context) {
    private val prefs = context.getSharedPreferences("hotspot_pin_vault", Context.MODE_PRIVATE)

    @Synchronized
    fun hasPin(): Boolean = prefs.contains("salt") && prefs.contains("hash")

    /** Call from a background dispatcher: PBKDF2 and commit are intentionally synchronous. */
    @Synchronized
    fun setPin(pin: CharArray) {
        var salt: ByteArray? = null
        var hash: ByteArray? = null
        try {
            require(pin.size in 4..12 && pin.all { it in '0'..'9' }) {
                "PIN must contain 4–12 digits"
            }
            val generatedSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            salt = generatedSalt
            val generatedHash = derive(pin, generatedSalt)
            hash = generatedHash
            val saved = prefs.edit()
                .putString("salt", Base64.encodeToString(generatedSalt, Base64.NO_WRAP))
                .putString("hash", Base64.encodeToString(generatedHash, Base64.NO_WRAP))
                .putInt("failures", 0)
                .putLong("lock_until", 0L)
                .commit()
            check(saved) { "Could not save PIN securely" }
        } finally {
            pin.fill('\u0000')
            salt?.fill(0)
            hash?.fill(0)
        }
    }

    @Synchronized
    fun verify(pin: CharArray): Boolean {
        var salt: ByteArray? = null
        var expected: ByteArray? = null
        var actual: ByteArray? = null
        try {
            val now = System.currentTimeMillis()
            if (now < prefs.getLong("lock_until", 0L)) return false

            val saltText = prefs.getString("salt", null) ?: return false
            val hashText = prefs.getString("hash", null) ?: return false
            val decodedSalt = try {
                Base64.decode(saltText, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return false
            }
            salt = decodedSalt
            val decodedHash = try {
                Base64.decode(hashText, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return false
            }
            expected = decodedHash
            if (decodedSalt.size != 16 || decodedHash.size != 32) return false

            val derivedHash = derive(pin, decodedSalt)
            actual = derivedHash
            val valid = MessageDigest.isEqual(decodedHash, derivedHash)
            if (valid) {
                prefs.edit().putInt("failures", 0).putLong("lock_until", 0L).apply()
            } else {
                val failures = prefs.getInt("failures", 0) + 1
                val lockUntil = if (failures >= 5) now + 30_000L else 0L
                prefs.edit()
                    .putInt("failures", if (failures >= 5) 0 else failures)
                    .putLong("lock_until", lockUntil)
                    .apply()
            }
            return valid
        } finally {
            pin.fill('\u0000')
            salt?.fill(0)
            expected?.fill(0)
            actual?.fill(0)
        }
    }

    private fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, 210_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
