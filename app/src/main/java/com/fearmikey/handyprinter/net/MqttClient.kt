package com.fearmikey.handyprinter.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

class MqttAuthException(val code: Int) : IOException(
    when (code) {
        4 -> "Wrong access code"
        5 -> "Not authorized (check the access code, LAN Only mode and Developer mode)"
        else -> "MQTT connection refused (code $code)"
    }
)

/** The broker answered SUBACK 0x80: it won't deliver [topic] (usually a wrong serial number). */
class MqttSubscribeException(val topic: String) : IOException("Subscription to $topic rejected")

/** The peer announced a packet larger than [MqttClient.MAX_PACKET_BYTES]; the session is dropped. */
class MqttPacketTooLargeException(val length: Int) : IOException("MQTT packet too large ($length bytes)")

/**
 * Minimal MQTT 3.1.1 client: just what the printer's local broker needs (CONNECT with
 * username/password, SUBSCRIBE and PUBLISH at QoS 0, PINGREQ). Blocking I/O; callers run it on
 * an IO dispatcher. Thread-safe for concurrent [publish]/[ping] while [readLoop] runs.
 */
class MqttClient internal constructor(
    private val socket: Socket?,
    rawInput: InputStream,
    private val output: OutputStream,
) : Closeable {
    constructor(socket: Socket) : this(socket, socket.inputStream, socket.outputStream)

    private val input = DataInputStream(BufferedInputStream(rawInput, 64 * 1024))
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
        if (type and 0xF0 != 0x20 || payload.size != 2) throw IOException("Expected CONNACK")
        val rc = payload[1].toInt() and 0xFF
        if (rc != 0) throw MqttAuthException(rc)
    }

    /**
     * Subscribes at QoS 0 and waits for the SUBACK. Throws [MqttSubscribeException] when the broker
     * rejects the topic (return code 0x80). PUBLISH packets that arrive before the SUBACK are handed
     * to [onEarlyMessage].
     */
    fun subscribe(topic: String, onEarlyMessage: (topic: String, payload: ByteArray) -> Unit = { _, _ -> }) {
        val id = packetId()
        val body = ByteArrayOutputStream().apply {
            write(id shr 8); write(id and 0xFF)
            writeString(topic)
            write(0) // QoS 0
        }.toByteArray()
        writePacket(0x82, body)
        while (true) {
            val (header, b) = readPacket()
            when (header and 0xF0) {
                0x90 -> {
                    if (b.size < 3) throw IOException("Malformed SUBACK")
                    val ackId = ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
                    if (ackId != id) continue
                    if ((b[2].toInt() and 0xFF) == 0x80) throw MqttSubscribeException(topic)
                    return
                }
                0x30 -> handlePublish(header, b, onEarlyMessage)
                else -> Unit
            }
        }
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
                0x30 -> handlePublish(header, body, onMessage)
                // SUBACK, PINGRESP, PUBACK: nothing to do
                else -> Unit
            }
        }
    }

    /** Malformed PUBLISH packets (too short for their topic / packet id) are skipped, not fatal. */
    private fun handlePublish(header: Int, body: ByteArray, onMessage: (String, ByteArray) -> Unit) {
        if (body.size < 2) return
        val qos = (header shr 1) and 0x03
        val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        var offset = 2 + topicLen
        if (offset > body.size) return
        val topic = String(body, 2, topicLen, Charsets.UTF_8)
        if (qos > 0) {
            if (offset + 2 > body.size) return
            val id = body.copyOfRange(offset, offset + 2)
            offset += 2
            // QoS 1 gets PUBACK, QoS 2 gets PUBREC (we subscribe at QoS 0, so neither is expected).
            if (qos == 1) writePacket(0x40, id) else writePacket(0x50, id)
        }
        onMessage(topic, body.copyOfRange(offset, body.size))
    }

    override fun close() {
        runCatching { synchronized(writeLock) { output.write(byteArrayOf(0xE0.toByte(), 0)); output.flush() } }
        runCatching { socket?.close() }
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

    internal fun readPacket(): Pair<Int, ByteArray> {
        val header = input.read()
        if (header < 0) throw EOFException("Connection closed by printer")
        var multiplier = 1
        var length = 0
        var digit: Int
        var count = 0
        do {
            digit = input.read()
            if (digit < 0) throw EOFException("Connection closed by printer")
            if (++count > 4) throw IOException("Malformed MQTT length")
            length += (digit and 0x7F) * multiplier
            multiplier *= 128
        } while (digit and 0x80 != 0)
        // Never trust the announced length: a full P1/X1 report is 10-50 KB.
        if (length > MAX_PACKET_BYTES) throw MqttPacketTooLargeException(length)
        val body = ByteArray(length)
        input.readFully(body)
        return header to body
    }

    private fun ByteArrayOutputStream.writeString(s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        write(bytes.size shr 8); write(bytes.size and 0xFF)
        write(bytes)
    }

    companion object {
        /** Largest packet accepted from the broker. */
        const val MAX_PACKET_BYTES = 4 * 1024 * 1024
    }
}
