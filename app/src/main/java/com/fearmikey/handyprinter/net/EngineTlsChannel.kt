package com.fearmikey.handyprinter.net

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import javax.net.ssl.SSLSession

/**
 * TLS over an already connected plain socket, driven through an [SSLEngine].
 *
 * Why not `SSLSocketFactory.createSocket(socket, host, port, autoClose)`: Android's Conscrypt
 * looks up the client session cache for such layered sockets with the *underlying* socket's port
 * (the FTP data port, different for every transfer), so the data channel never resumed the
 * control channel's session, which servers with `require_ssl_reuse` reject. An engine created
 * with `SSLContext.createSSLEngine(host, controlPort)` uses exactly that host/port as the cache
 * key on both Conscrypt and the JDK, so the session is resumed. The control channel must use an
 * engine too: Conscrypt creates an engine's native SSL from a different SSL_CTX than a client
 * SSLSocket's, and BoringSSL refuses to resume a session across them
 * (ATTEMPT_TO_REUSE_SESSION_IN_DIFFERENT_CONTEXT, seen on Android 17).
 */
class EngineTlsChannel(private val socket: Socket, private val engine: SSLEngine) : Closeable {
    private val netIn = socket.getInputStream()
    private val netOut = socket.getOutputStream()
    /** Received TLS records, write mode. */
    private var peerNet = ByteBuffer.allocate(engine.session.packetBufferSize)
    /** Decrypted application data, write mode (position = bytes available). */
    private var peerApp = ByteBuffer.allocate(engine.session.applicationBufferSize)
    private var myNet = ByteBuffer.allocate(engine.session.packetBufferSize)
    private var inboundDone = false
    private val lock = Any()

    val session: SSLSession get() = engine.session

    fun handshake() {
        engine.beginHandshake()
        var hs = engine.handshakeStatus
        while (hs != HandshakeStatus.FINISHED && hs != HandshakeStatus.NOT_HANDSHAKING) {
            hs = when (hs) {
                HandshakeStatus.NEED_WRAP -> wrap(EMPTY)
                HandshakeStatus.NEED_UNWRAP -> {
                    val r = unwrap()
                    if (r == null) throw IOException("Connection closed during TLS handshake")
                    r
                }
                HandshakeStatus.NEED_TASK -> {
                    runTasks()
                    engine.handshakeStatus
                }
                else -> engine.handshakeStatus
            }
        }
    }

    val input: InputStream = object : InputStream() {
        private val one = ByteArray(1)
        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (peerApp.position() == 0) {
                if (inboundDone) return -1
                val hs = unwrap() ?: return -1
                if (hs == HandshakeStatus.NEED_TASK) runTasks()
                if (hs == HandshakeStatus.NEED_WRAP) wrap(EMPTY)
            }
            peerApp.flip()
            val n = minOf(len, peerApp.remaining())
            peerApp.get(b, off, n)
            peerApp.compact()
            return n
        }
    }

    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            val src = ByteBuffer.wrap(b, off, len)
            while (src.hasRemaining()) wrap(src)
        }

        override fun flush() = netOut.flush()
    }

    /** Encrypts [src] (or a handshake message) and sends it. Returns the handshake status. */
    private fun wrap(src: ByteBuffer): HandshakeStatus = synchronized(lock) {
        while (true) {
            myNet.clear()
            val r = engine.wrap(src, myNet)
            when (r.status) {
                Status.BUFFER_OVERFLOW -> myNet = ByteBuffer.allocate(myNet.capacity() * 2)
                Status.CLOSED -> {
                    flushNet()
                    if (src.hasRemaining()) throw IOException("TLS connection closed")
                    return r.handshakeStatus
                }
                else -> {
                    flushNet()
                    return r.handshakeStatus
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw IllegalStateException()
    }

    private fun flushNet() {
        myNet.flip()
        if (myNet.hasRemaining()) {
            netOut.write(myNet.array(), myNet.arrayOffset() + myNet.position(), myNet.remaining())
            netOut.flush()
        }
    }

    /**
     * Decrypts the next record into [peerApp], reading from the network as needed. Returns the
     * handshake status, or null at end of stream (close_notify or the peer closed the socket).
     */
    private fun unwrap(): HandshakeStatus? {
        while (true) {
            peerNet.flip()
            val r = try {
                engine.unwrap(peerNet, peerApp)
            } finally {
                peerNet.compact()
            }
            when (r.status) {
                Status.OK -> return r.handshakeStatus
                Status.CLOSED -> {
                    inboundDone = true
                    return null
                }
                Status.BUFFER_OVERFLOW -> {
                    val bigger = ByteBuffer.allocate(peerApp.capacity() + engine.session.applicationBufferSize)
                    peerApp.flip()
                    bigger.put(peerApp)
                    peerApp = bigger
                }
                Status.BUFFER_UNDERFLOW -> {
                    if (peerNet.remaining() == 0) {
                        val bigger = ByteBuffer.allocate(peerNet.capacity() + engine.session.packetBufferSize)
                        peerNet.flip()
                        bigger.put(peerNet)
                        peerNet = bigger
                    }
                    val n = netIn.read(peerNet.array(), peerNet.arrayOffset() + peerNet.position(), peerNet.remaining())
                    if (n < 0) {
                        inboundDone = true
                        runCatching { engine.closeInbound() }
                        return null
                    }
                    peerNet.position(peerNet.position() + n)
                }
                null -> return null
            }
        }
    }

    private fun runTasks() {
        while (true) {
            val task = engine.delegatedTask ?: break
            task.run()
        }
    }

    /** Sends close_notify (ends an upload cleanly) and closes the socket. */
    override fun close() {
        runCatching {
            engine.closeOutbound()
            var guard = 0
            while (!engine.isOutboundDone && guard++ < 4) wrap(EMPTY)
        }
        runCatching { socket.close() }
    }

    private companion object {
        val EMPTY: ByteBuffer = ByteBuffer.allocate(0)
    }
}
