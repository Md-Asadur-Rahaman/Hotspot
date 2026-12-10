package com.example.hotspot.security

import android.util.Base64
import java.security.KeyPairGenerator
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-256-GCM authenticated encryption. The random IV is transmitted with each ciphertext. */
object CryptoManager {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    data class Sealed(val iv: String, val ciphertext: String)

    fun newSessionKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    fun encrypt(plainText: ByteArray, key: SecretKey): Sealed {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plainText)
        return Sealed(Base64.encodeToString(cipher.iv, Base64.NO_WRAP), Base64.encodeToString(encrypted, Base64.NO_WRAP))
    }

    fun decrypt(sealed: Sealed, key: SecretKey): ByteArray {
        val iv = Base64.decode(sealed.iv, Base64.NO_WRAP)
        val data = Base64.decode(sealed.ciphertext, Base64.NO_WRAP)
        require(iv.size == 12) { "Invalid AES-GCM IV" }
        return Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            doFinal(data)
        }
    }

    /** RSA-3072 key pair for exchanging a random AES session key. Private keys must remain local. */
    fun generateRsaKeyPair() = KeyPairGenerator.getInstance("RSA").apply { initialize(3072, SecureRandom()) }.generateKeyPair()

    fun wrapSessionKey(key: SecretKey, peerPublicKey: java.security.PublicKey): String {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        val spec = javax.crypto.spec.OAEPParameterSpec("SHA-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, javax.crypto.spec.PSource.PSpecified.DEFAULT)
        cipher.init(Cipher.ENCRYPT_MODE, peerPublicKey, spec)
        return Base64.encodeToString(cipher.doFinal(key.encoded), Base64.NO_WRAP)
    }

    fun unwrapSessionKey(wrapped: String, privateKey: java.security.PrivateKey): SecretKey {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        val spec = javax.crypto.spec.OAEPParameterSpec("SHA-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, javax.crypto.spec.PSource.PSpecified.DEFAULT)
        cipher.init(Cipher.DECRYPT_MODE, privateKey, spec)
        return javax.crypto.spec.SecretKeySpec(cipher.doFinal(Base64.decode(wrapped, Base64.NO_WRAP)), "AES")
    }

    fun encodePublicKey(publicKey: java.security.PublicKey): String = Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)
    fun decodePublicKey(encoded: String): java.security.PublicKey = java.security.KeyFactory.getInstance("RSA").generatePublic(java.security.spec.X509EncodedKeySpec(Base64.decode(encoded, Base64.NO_WRAP)))
}
