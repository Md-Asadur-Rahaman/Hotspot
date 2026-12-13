package com.example.hotspot.networking

import android.os.Handler
import android.os.Looper
import com.example.hotspot.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.SecretKey

/**
 * Encrypted local TCP transport. One host can accept a replacement peer after a disconnect.
 * The current protocol uses ephemeral RSA-OAEP + AES-256-GCM. It does NOT authenticate the
 * peer's public key; applications must verify a fingerprint out-of-band before trusting it.
 */
object LocalTcpTransport {
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val MAX_LINE = 1_500_000
    private const val HANDSHAKE_TIMEOUT_MS = 20_000

    internal data class Session(val socket: Socket, val output: BufferedWriter, val input: BufferedReader, val key: SecretKey) {
        private val writeLock = Any()
        fun send(value: String) = synchronized(writeLock) {
            check(!socket.isClosed) { "Peer disconnected" }
            val sealed = CryptoManager.encrypt(value.toByteArray(Charsets.UTF_8), key)
            val frame = "MSG:${sealed.iv}:${sealed.ciphertext}"
            require(frame.length <= MAX_LINE) { "Message is too large" }
            output.write(frame); output.newLine(); output.flush()
        }
    }

    private fun writer(socket: Socket) = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
    private fun reader(socket: Socket) = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
    private fun writeLine(out: BufferedWriter, line: String) { out.write(line); out.newLine(); out.flush() }

    private fun readBoundedLine(input: BufferedReader, maxLength: Int): String? {
        val value = StringBuilder(minOf(maxLength, 256))
        while (true) {
            val next = input.read()
            if (next == -1) return if (value.isEmpty()) null else value.toString()
            if (next == '\n'.code) return value.toString()
            if (next == '\r'.code) continue
            require(value.length < maxLength) { "Incoming frame exceeds the allowed size" }
            value.append(next.toChar())
        }
    }

    private fun serverHandshake(out: BufferedWriter, input: BufferedReader): SecretKey {
        val identity = CryptoManager.generateRsaKeyPair()
        writeLine(out, "HELLO:${CryptoManager.encodePublicKey(identity.public)}")
        val keyLine = readBoundedLine(input, 16_384) ?: error("Peer ended key exchange")
        require(keyLine.startsWith("KEY:") && keyLine.length <= 16_384) { "Invalid session key response" }
        return CryptoManager.unwrapSessionKey(keyLine.removePrefix("KEY:"), identity.private)
    }

    private fun clientHandshake(out: BufferedWriter, input: BufferedReader): SecretKey {
        val serverLine = readBoundedLine(input, 16_384) ?: error("Host ended key exchange")
        require(serverLine.startsWith("HELLO:") && serverLine.length <= 16_384) { "Invalid host handshake" }
        val serverKey = CryptoManager.decodePublicKey(serverLine.removePrefix("HELLO:"))
        val session = CryptoManager.newSessionKey()
        writeLine(out, "KEY:${CryptoManager.wrapSessionKey(session, serverKey)}")
        return session
    }

    private fun decryptFrame(line: String, key: SecretKey): String {
        require(line.length <= MAX_LINE && line.startsWith("MSG:")) { "Invalid encrypted frame" }
        val parts = line.split(':', limit = 3)
        require(parts.size == 3) { "Malformed encrypted message" }
        return CryptoManager.decrypt(CryptoManager.Sealed(parts[1], parts[2]), key).toString(Charsets.UTF_8)
    }

    private fun configure(socket: Socket) {
        socket.tcpNoDelay = true
        socket.keepAlive = true
        socket.soTimeout = HANDSHAKE_TIMEOUT_MS
    }

    class Server internal constructor(private val serverSocket: ServerSocket) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        @Volatile private var active: Session? = null

        /** Remote client address, available only while a peer session is active. */
        val remoteHost: String
            get() = active?.socket?.inetAddress?.hostAddress.orEmpty()

        internal fun accept(onMessage: (String) -> Unit, onConnection: (Boolean) -> Unit) {
            Thread({
                while (!closed.get()) {
                    var socket: Socket? = null
                    try {
                        socket = serverSocket.accept()
                        configure(socket)
                        val input = reader(socket); val output = writer(socket)
                        val key = serverHandshake(output, input)
                        socket.soTimeout = 0
                        val session = Session(socket, output, input, key)
                        active?.socket?.let { runCatching { it.close() } }
                        active = session
                        mainHandler.post { onConnection(true) }
                        while (!closed.get() && !socket.isClosed) {
                            val line = readBoundedLine(input, MAX_LINE) ?: break
                            val plain = decryptFrame(line, key)
                            mainHandler.post { onMessage(plain) }
                        }
                    } catch (_: SocketException) {
                        if (closed.get()) break
                    } catch (_: Exception) {
                        // A malformed peer is dropped; the listener remains available for a new peer.
                    } finally {
                        if (active?.socket === socket) active = null
                        runCatching { socket?.close() }
                        if (!closed.get()) mainHandler.post { onConnection(false) }
                    }
                }
            }, "hotspot-server-accept").apply { isDaemon = true; start() }
        }

        suspend fun send(message: String) = withContext(Dispatchers.IO) {
            check(!closed.get()) { "Server stopped" }
            (active ?: error("No encrypted peer connected yet")).send(message)
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { active?.socket?.close() }
                runCatching { serverSocket.close() }
                active = null
            }
        }
    }

    class Client internal constructor(private val session: Session) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        val remoteHost: String get() = session.socket.inetAddress?.hostAddress.orEmpty()
        val remotePort: Int get() = session.socket.port
        suspend fun send(message: String) = withContext(Dispatchers.IO) {
            check(!closed.get()) { "Connection closed" }
            session.send(message)
        }
        override fun close() { if (closed.compareAndSet(false, true)) runCatching { session.socket.close() } }
    }

    suspend fun startServer(port: Int, onMessage: (String) -> Unit, onConnection: (Boolean) -> Unit = {}): Server = withContext(Dispatchers.IO) {
        require(port in 1..65535)
        val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        Server(socket).also { it.accept(onMessage, onConnection) }
    }

    suspend fun connect(host: String, port: Int, onMessage: (String) -> Unit, onConnection: (Boolean) -> Unit = {}): Client = withContext(Dispatchers.IO) {
        require(host.isNotBlank()) { "Enter the host IP address" }
        require(port in 1..65535) { "Invalid port" }
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host.trim(), port), 10_000)
            configure(socket)
            val output = writer(socket); val input = reader(socket)
            val key = clientHandshake(output, input)
            socket.soTimeout = 0
            val client = Client(Session(socket, output, input, key))
            mainHandler.post { onConnection(true) }
            Thread({
                try {
                    while (!socket.isClosed) {
                        val line = readBoundedLine(input, MAX_LINE) ?: break
                        mainHandler.post { onMessage(decryptFrame(line, key)) }
                    }
                } catch (_: Exception) {
                    // Connection closure is reported below; malformed frames terminate this session.
                } finally {
                    mainHandler.post { onConnection(false) }
                    runCatching { socket.close() }
                }
            }, "hotspot-client-reader").apply { isDaemon = true; start() }
            client
        } catch (t: Throwable) {
            runCatching { socket.close() }
            throw t
        }
    }
}
