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

    @Synchronized fun hasPin(): Boolean = prefs.contains("salt") && prefs.contains("hash")

    @Synchronized fun setPin(pin: CharArray) {
        require(pin.size in 4..12 && pin.all { it in '0'..'9' }) { "PIN must contain 4–12 digits" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt)
        prefs.edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt("failures", 0).putLong("lock_until", 0L).apply()
        pin.fill('\u0000')
    }

    @Synchronized fun verify(pin: CharArray): Boolean {
        val now = System.currentTimeMillis()
        if (now < prefs.getLong("lock_until", 0L)) { pin.fill('\u0000'); return false }
        val salt = prefs.getString("salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        val expected = prefs.getString("hash", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (salt == null || expected == null) { pin.fill('\u0000'); return false }
        val actual = derive(pin, salt)
        pin.fill('\u0000')
        val valid = MessageDigest.isEqual(expected, actual)
        if (valid) prefs.edit().putInt("failures", 0).putLong("lock_until", 0L).apply()
        else {
            val failures = prefs.getInt("failures", 0) + 1
            val lockUntil = if (failures >= 5) now + 30_000L else 0L
            prefs.edit().putInt("failures", if (failures >= 5) 0 else failures).putLong("lock_until", lockUntil).apply()
        }
        actual.fill(0)
        return valid
    }

    private fun derive(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, 210_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
}
