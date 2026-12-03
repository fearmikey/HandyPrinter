package com.fearmikey.handyprinter.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Camera of the P1 / A1 series: TLS on port 6000, an 80-byte auth packet, then a stream of
 * JPEG frames each preceded by a 16-byte little-endian header (payload size first).
 */
object JpegCameraStream {
    const val PORT = 6000

    suspend fun run(
        host: String,
        accessCode: String,
        tls: PrinterTls,
        onFrame: (Bitmap) -> Unit,
    ) = withContext(Dispatchers.IO) {
        tls.connect(host, PORT, timeoutMs = 10_000).use { socket ->
            socket.soTimeout = 15_000
            socket.outputStream.apply {
                write(authPacket(accessCode))
                flush()
            }
            val input = DataInputStream(socket.inputStream.buffered(256 * 1024))
            val header = ByteArray(16)
            val options = BitmapFactory.Options().apply { inMutable = false }
            var buffer = ByteArray(256 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                input.readFully(header)
                val size = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (size <= 0 || size > 8 * 1024 * 1024) throw IOException("Bad camera frame size $size")
                if (buffer.size < size) buffer = ByteArray(size)
                input.readFully(buffer, 0, size)
                val isJpeg = buffer[0] == 0xFF.toByte() && buffer[1] == 0xD8.toByte()
                if (!isJpeg) continue
                BitmapFactory.decodeByteArray(buffer, 0, size, options)?.let(onFrame)
            }
        }
    }

    internal fun authPacket(accessCode: String): ByteArray {
        val buf = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x40)
        buf.putInt(0x3000)
        buf.putInt(0)
        buf.putInt(0)
        buf.put("bblp".toByteArray().copyOf(32))
        buf.put(accessCode.toByteArray().copyOf(32))
        return buf.array()
    }
}

/**
 * The X1 / H2 series serve RTSP over TLS (rtsps, port 322). Media3's RTSP client speaks plain
 * RTSP, so this forwards a loopback-only plain socket to the printer through TLS. RTP is
 * interleaved on the same TCP connection (the player forces RTP over TCP), so one socket pair
 * carries everything.
 */
class RtspTlsProxy(
    private val host: String,
    private val tls: PrinterTls,
    private val remotePort: Int = 322,
) : Closeable {
    private val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
    val localPort: Int get() = server.localPort
    private var acceptJob: Job? = null

    fun start(scope: CoroutineScope) {
        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try { server.accept() } catch (_: IOException) { break }
                launch { bridge(client) }
            }
        }
    }

    private fun CoroutineScope.bridge(client: Socket) {
        val remote = try {
            tls.connect(host, remotePort, timeoutMs = 10_000).apply { soTimeout = 0 }
        } catch (e: Exception) {
            runCatching { client.close() }
            return
        }
        val closeBoth = {
            runCatching { client.close() }
            runCatching { remote.close() }
            Unit
        }
        launch(Dispatchers.IO) { pump(client.getInputStream(), remote.outputStream); closeBoth() }
        launch(Dispatchers.IO) { pump(remote.inputStream, client.getOutputStream()); closeBoth() }
    }

    private fun pump(input: InputStream, output: OutputStream) {
        val buf = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: IOException) {
        }
    }

    override fun close() {
        acceptJob?.cancel()
        runCatching { server.close() }
    }
}
