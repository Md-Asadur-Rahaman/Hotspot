package com.example.hotspot.media

import android.content.Context
import android.util.Base64
import com.example.hotspot.networking.ChatEvent
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Reassembles file frames with path traversal, size, order and digest validation. */
class IncomingFileReceiver(context: Context) {
    private val directory = File(context.filesDir, "received").apply { mkdirs() }
    private data class Transfer(
        val file: File,
        val output: FileOutputStream,
        val expectedSize: Long,
        val expectedHash: String,
        var bytes: Long = 0,
        var nextSequence: Int = 0
    )
    private val active = mutableMapOf<String, Transfer>()

    @Synchronized fun accept(event: ChatEvent): File? = when (event) {
        is ChatEvent.FileStart -> {
            require(event.id.matches(Regex("[A-Za-z0-9_-]{8,64}"))) { "Invalid transfer identifier" }
            require(event.size in 1..(200L * 1024 * 1024)) { "File exceeds 200 MB limit" }
            require(event.name.isNotBlank() && event.name.length <= 180) { "Invalid file name" }
            require(event.sha256.matches(Regex("(?i)[0-9a-f]{64}"))) { "Invalid file digest" }
            active.remove(event.id)?.let { runCatching { it.output.close() }; it.file.delete() }
            require(active.size < 3) { "Too many simultaneous transfers" }
            require(active.values.sumOf { it.expectedSize } + event.size <= 200L * 1024 * 1024) { "Concurrent transfer limit exceeded" }
            val safeName = event.name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_").take(100).ifBlank { "received.bin" }
            val file = File(directory, "${event.id}-$safeName.part").canonicalFile
            require(file.parentFile == directory.canonicalFile) { "Invalid destination path" }
            active[event.id] = Transfer(file, FileOutputStream(file), event.size, event.sha256.lowercase())
            null
        }
        is ChatEvent.FileChunk -> {
            val transfer = active[event.id] ?: error("Unknown file transfer")
            require(event.sequence == transfer.nextSequence) { "Out-of-order file chunk" }
            require(event.sequence < 10_000) { "Too many file chunks" }
            val bytes = Base64.decode(event.base64, Base64.NO_WRAP)
            require(bytes.isNotEmpty() && bytes.size <= 400 * 1024 && transfer.bytes + bytes.size <= transfer.expectedSize) { "Invalid file chunk size" }
            transfer.output.write(bytes)
            transfer.bytes += bytes.size
            transfer.nextSequence++
            null
        }
        is ChatEvent.FileEnd -> {
            val transfer = active.remove(event.id) ?: error("Unknown file transfer")
            try {
                transfer.output.flush(); transfer.output.fd.sync(); transfer.output.close()
                require(transfer.bytes == transfer.expectedSize) { "Incomplete file transfer" }
                val digest = MessageDigest.getInstance("SHA-256")
                transfer.file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                require(actual == transfer.expectedHash) { "File integrity check failed" }
                val finalFile = File(directory, transfer.file.name.removeSuffix(".part"))
                check(transfer.file.renameTo(finalFile)) { "Could not finalize received file" }
                finalFile
            } catch (error: Exception) {
                runCatching { transfer.output.close() }
                transfer.file.delete()
                throw error
            }
        }
        else -> null
    }

    @Synchronized fun close() {
        active.values.forEach { runCatching { it.output.close() }; it.file.delete() }
        active.clear()
    }
}
