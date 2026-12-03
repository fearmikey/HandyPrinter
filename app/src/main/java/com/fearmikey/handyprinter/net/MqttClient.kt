package com.fearmikey.handyprinter.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import javax.net.ssl.SSLSocket

class MqttAuthException(val code: Int) : IOException(
    when (code) {
        4 -> "Wrong access code"
        5 -> "Not authorized (is LAN mode / developer mode enabled on the printer?)"
        else -> "MQTT connection refused (code $code)"
    }
)

/**
 * Minimal MQTT 3.1.1 client: just what the printer's local broker needs (CONNECT with
 * username/password, SUBSCRIBE and PUBLISH at QoS 0, PINGREQ). Blocking I/O; callers run it on
 * an IO dispatcher. Thread-safe for concurrent [publish]/[ping] while [readLoop] runs.
 */
class MqttClient(private val socket: SSLSocket) : Closeable {
    private val input = DataInputStream(BufferedInputStream(socket.inputStream, 64 * 1024))
    private val output: OutputStream = socket.outputStream
    private val writeLock = Any()
    private var nextPacketId = 1

    fun connect(clientId: String, username: String, password: String, keepAliveSec: Int) {
        val body = ByteArrayOutputStream().apply {
            writeString("MQTT")
            write(4) // protocol level 3.1.1
            write(0x80 or 0x40 or 0x02) // username, password, clean session
            write(keepAliveSec shr 8); write(keepAliveSec and 0xFF)
            writeString(clientId)
            writeString(username)
            writeString(password)
        }.toByteArray()
        writePacket(0x10, body)

        val (type, payload) = readPacket()
        if (type and 0xF0 != 0x20 || payload.size < 2) throw IOException("Expected CONNACK")
        val rc = payload[1].toInt() and 0xFF
        if (rc != 0) throw MqttAuthException(rc)
    }

    fun subscribe(topic: String) {
        val id = packetId()
        val body = ByteArrayOutputStream().apply {
            write(id shr 8); write(id and 0xFF)
            writeString(topic)
            write(0) // QoS 0
        }.toByteArray()
        writePacket(0x82, body)
    }

    fun publish(topic: String, payload: ByteArray) {
        val body = ByteArrayOutputStream(payload.size + topic.length + 2).apply {
            writeString(topic)
            write(payload)
        }.toByteArray()
        writePacket(0x30, body)
    }

    fun ping() = writePacket(0xC0, ByteArray(0))

    /** Blocks, delivering PUBLISH messages until the socket closes or times out. */
    fun readLoop(onMessage: (topic: String, payload: ByteArray) -> Unit) {
        while (true) {
            val (header, body) = readPacket()
            when (header and 0xF0) {
                0x30 -> {
                    val qos = (header shr 1) and 0x03
                    val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
                    val topic = String(body, 2, topicLen, Charsets.UTF_8)
                    var offset = 2 + topicLen
                    if (qos > 0) {
                        val id = body.copyOfRange(offset, offset + 2)
                        offset += 2
                        writePacket(0x40, id) // PUBACK
                    }
                    onMessage(topic, body.copyOfRange(offset, body.size))
                }
                // SUBACK, PINGRESP, PUBACK: nothing to do
                else -> Unit
            }
        }
    }

    override fun close() {
        runCatching { synchronized(writeLock) { output.write(byteArrayOf(0xE0.toByte(), 0)); output.flush() } }
        runCatching { socket.close() }
    }

    private fun packetId(): Int = synchronized(writeLock) {
        val id = nextPacketId
        nextPacketId = if (nextPacketId >= 0xFFFF) 1 else nextPacketId + 1
        id
    }

    private fun writePacket(header: Int, body: ByteArray) {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(header)
        var len = body.size
        do {
            var digit = len % 128
            len /= 128
            if (len > 0) digit = digit or 0x80
            out.write(digit)
        } while (len > 0)
        out.write(body)
        synchronized(writeLock) {
            output.write(out.toByteArray())
            output.flush()
        }
    }

    private fun readPacket(): Pair<Int, ByteArray> {
        val header = input.read()
        if (header < 0) throw EOFException("Connection closed by printer")
        var multiplier = 1
        var length = 0
        var digit: Int
        var count = 0
        do {
            digit = input.read()
            if (digit < 0) throw EOFException("Connection closed by printer")
            length += (digit and 0x7F) * multiplier
            multiplier *= 128
            if (++count > 4) throw IOException("Malformed MQTT length")
        } while (digit and 0x80 != 0)
        val body = ByteArray(length)
        input.readFully(body)
        return header to body
    }

    private fun ByteArrayOutputStream.writeString(s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        write(bytes.size shr 8); write(bytes.size and 0xFF)
        write(bytes)
    }
}
