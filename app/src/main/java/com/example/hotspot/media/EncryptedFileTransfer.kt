package com.example.hotspot.media

import com.example.hotspot.security.CryptoManager
import javax.crypto.SecretKey
import java.io.InputStream
import java.io.OutputStream

/** Encrypts a file in bounded chunks before it is written to the transport. Each chunk gets a fresh GCM IV. */
object EncryptedFileTransfer {
    private const val CHUNK_SIZE = 64 * 1024
    fun encrypt(input: InputStream, output: OutputStream, key: SecretKey) {
        val buffer = ByteArray(CHUNK_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            val sealed = CryptoManager.encrypt(buffer.copyOf(count), key)
            val iv = android.util.Base64.decode(sealed.iv, android.util.Base64.NO_WRAP)
            val cipher = android.util.Base64.decode(sealed.ciphertext, android.util.Base64.NO_WRAP)
            output.write(iv.size); output.write(iv); output.write(cipher.size ushr 24); output.write(cipher.size ushr 16); output.write(cipher.size ushr 8); output.write(cipher.size); output.write(cipher); output.flush()
        }
        output.write(0); output.flush()
    }
    fun decrypt(input: InputStream, output: OutputStream, key: SecretKey) {
        while (true) {
            val ivLength = input.read(); if (ivLength < 0 || ivLength == 0) break
            require(ivLength == 12) { "Invalid encrypted file frame" }
            val iv = ByteArray(ivLength); readFully(input, iv)
            val b1 = input.read(); val b2 = input.read(); val b3 = input.read(); val b4 = input.read()
            require(b1 >= 0 && b2 >= 0 && b3 >= 0 && b4 >= 0) { "Truncated encrypted file header" }
            val length = (b1 shl 24) or (b2 shl 16) or (b3 shl 8) or b4
            require(length in 16..(CHUNK_SIZE + 32)) { "Invalid encrypted file chunk" }
            val data = ByteArray(length); readFully(input, data)
            val sealed = CryptoManager.Sealed(android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP), android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP))
            output.write(CryptoManager.decrypt(sealed, key))
        }
        output.flush()
    }
    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            if (count < 0) throw java.io.EOFException("Truncated encrypted file")
            offset += count
        }
    }
}
