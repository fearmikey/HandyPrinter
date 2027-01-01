package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.net.MqttClient
import com.fearmikey.handyprinter.net.MqttPacketTooLargeException
import com.fearmikey.handyprinter.net.MqttSubscribeException
import com.fearmikey.handyprinter.net.SsdpDiscovery
import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.ReportParser
import com.fearmikey.handyprinter.printer.ReportWatchdog
import com.fearmikey.handyprinter.net.CertificateMismatchException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

/** MQTT framing, report parsing across reconnects, watchdog, error mapping. */
class ConnectionRobustnessTest {
    private fun client(vararg packets: ByteArray): Pair<MqttClient, ByteArrayOutputStream> {
        val out = ByteArrayOutputStream()
        val input = ByteArrayInputStream(packets.fold(ByteArray(0)) { a, b -> a + b })
        return MqttClient(null, input, out) to out
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private fun publish(topic: String, payload: String): ByteArray {
        val t = topic.toByteArray()
        val body = bytes(t.size shr 8, t.size and 0xFF) + t + payload.toByteArray()
        require(body.size < 128)
        return bytes(0x30, body.size) + body
    }

    @Test
    fun hugeRemainingLengthIsRejectedWithoutAllocating() {
        // PUBLISH announcing 0x0FFFFFFF - 1 bytes (about 268 MB), the fake printer's "hugelen".
        val (c, _) = client(bytes(0x30, 0xFE, 0xFF, 0xFF, 0x7F))
        try {
            c.readLoop { _, _ -> fail("no message expected") }
            fail("expected MqttPacketTooLargeException")
        } catch (e: MqttPacketTooLargeException) {
            assertTrue(e.length > MqttClient.MAX_PACKET_BYTES)
        }
    }

    @Test
    fun malformedPublishIsSkippedNotFatal() {
        val got = mutableListOf<String>()
        val (c, _) = client(
            bytes(0x30, 0x00), // empty PUBLISH
            bytes(0x30, 0x03, 0x00, 0x10, 0x41), // topic length 16 but 1 byte left
            publish("device/X/report", "{}"),
        )
        try {
            c.readLoop { topic, _ -> got += topic }
            fail("expected EOF")
        } catch (_: EOFException) {
        }
        assertEquals(listOf("device/X/report"), got)
    }

    @Test
    fun subackFailureThrows() {
        val (c, _) = client(bytes(0x90, 0x03, 0x00, 0x01, 0x80))
        try {
            c.subscribe("device/01P00A000000009/report")
            fail("expected MqttSubscribeException")
        } catch (e: MqttSubscribeException) {
            assertEquals(
                ConnectionError.SubscribeRejected("01P00A000000009"),
                ConnectionError.from(e, "h", 8883),
            )
        }
        val (ok, out) = client(bytes(0x90, 0x03, 0x00, 0x01, 0x00))
        ok.subscribe("device/S/report")
        assertEquals(0x82, out.toByteArray()[0].toInt() and 0xFF)
    }

    @Test
    fun connackMustBeTwoBytes() {
        val (c, _) = client(bytes(0x20, 0x03, 0x00, 0x00, 0x00))
        try {
            c.connect("id", "bblp", "code", 30)
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("Expected CONNACK", e.message)
        }
    }

    private val running = """{"print":{"command":"push_status","msg":0,"gcode_state":"PAUSE","mc_percent":37,
        |"nozzle_temper":220,"nozzle_target_temper":220,"bed_temper":60,"bed_target_temper":60,
        |"subtask_name":"Benchy","print_error":50348044,"layer_num":5,"total_layer_num":100}}""".trimMargin()

    @Test
    fun reconnectKeepsLastStateUntilFullReport() {
        val p = ReportParser()
        assertEquals(GcodeState.PAUSE, p.onMessage(running)!!.gcodeState)
        p.beginResync()
        // get_version answer and a partial push before the pushall answer: no IDLE / 0° flash.
        val v = p.onMessage("""{"info":{"command":"get_version","module":[]}}""")!!
        assertEquals(GcodeState.PAUSE, v.gcodeState)
        assertEquals(220f, v.nozzleTemp)
        val partial = p.onMessage("""{"print":{"command":"push_status","msg":1,"bed_temper":61}}""")!!
        assertEquals(GcodeState.PAUSE, partial.gcodeState)
        assertEquals(37, partial.progress)
        assertEquals(61f, partial.bedTemp)
        // Full report: fields it doesn't carry any more (the old print_error) are gone.
        val full = p.onMessage(
            """{"print":{"command":"push_status","msg":0,"gcode_state":"RUNNING","mc_percent":38,
            |"nozzle_temper":221,"bed_temper":60,"subtask_name":"Benchy"}}""".trimMargin(),
        )!!
        assertEquals(GcodeState.RUNNING, full.gcodeState)
        assertEquals(0L, full.printError)
        // Afterwards partials merge into the new document as usual.
        assertEquals(39, p.onMessage("""{"print":{"command":"push_status","mc_percent":39}}""")!!.progress)
    }

    @Test
    fun emptyAndAbsurdValues() {
        val p = ReportParser()
        assertNull(p.onMessage(""))
        val s = p.onMessage(
            """{"print":{"nozzle_temper":-40,"bed_temper":1000000000,"mc_percent":-5,
            |"layer_num":500,"total_layer_num":10,"mc_remaining_time":-3}}""".trimMargin(),
        )!!
        assertEquals(0f, s.nozzleTemp)
        assertEquals(0f, s.bedTemp)
        assertEquals(0, s.progress)
        assertEquals(10, s.layer)
        assertEquals(0, s.remainingMinutes)
        assertEquals(25f, ReportParser.temp(25.0))
    }

    @Test
    fun watchdogRetriesThenReconnects() {
        val w = ReportWatchdog(retryAfterMs = 30_000, giveUpAfterMs = 45_000)
        w.reset(0)
        assertEquals(ReportWatchdog.Action.NONE, w.check(29_000, watching = true))
        assertEquals(ReportWatchdog.Action.PUSHALL, w.check(30_000, watching = true))
        assertEquals(ReportWatchdog.Action.NONE, w.check(40_000, watching = true))
        assertEquals(ReportWatchdog.Action.RECONNECT, w.check(45_000, watching = true))
        // A report resets it.
        w.reset(50_000)
        assertEquals(ReportWatchdog.Action.NONE, w.check(70_000, watching = true))
        // Idle printers may stay silent.
        assertEquals(ReportWatchdog.Action.NONE, w.check(500_000, watching = false))
        assertEquals(ReportWatchdog.Action.NONE, w.check(510_000, watching = true))
    }

    @Test
    fun friendlyErrors() {
        val h = "192.168.1.5"
        assertEquals(ConnectionError.ConnectionRefused(h, 8883),
            ConnectionError.from(java.net.ConnectException("failed to connect: ECONNREFUSED (Connection refused)"), h, 8883))
        assertEquals(ConnectionError.NoAnswer(h, 8883), ConnectionError.from(java.net.NoRouteToHostException(), h, 8883))
        assertEquals(ConnectionError.CertificateChanged,
            ConnectionError.from(SSLHandshakeException("x").apply { initCause(CertificateMismatchException("ab")) }, h, 990))
        assertEquals(ConnectionError.TlsFailed, ConnectionError.from(SSLHandshakeException("bad"), h, 990))
        assertEquals(ConnectionError.Closed, ConnectionError.from(java.net.SocketException("Connection reset"), h, 990))
        assertEquals(ConnectionError.FtpLoginRejected,
            ConnectionError.from(com.fearmikey.handyprinter.net.FtpException(530, "no"), h, 990))
        assertEquals(R.string.conn_error_not_authorized, ConnectionError.Refused(5).textRes)
        assertEquals(0, ConnectionError.NoReports.textArgs.size)
    }

    @Test
    fun staleFlag() {
        assertFalse(ConnectionStatus.Connected.isStale)
        assertTrue(ConnectionStatus.Connecting.isStale)
        assertTrue(ConnectionStatus.Failed(ConnectionError.NoReports, retrying = true).isStale)
        assertTrue(ConnectionStatus.Disconnected.isStale)
    }

    @Test
    fun refreshReconnectsWhenThereIsNoSession() {
        assertTrue(ConnectionStatus.CertificateChanged("bb").refreshReconnects)
        assertTrue(ConnectionStatus.AuthFailed(ConnectionError.Refused(4)).refreshReconnects)
        assertTrue(ConnectionStatus.Failed(ConnectionError.Closed, retrying = true).refreshReconnects)
        assertTrue(ConnectionStatus.Disconnected.refreshReconnects)
        assertFalse(ConnectionStatus.Connected.refreshReconnects)
        assertFalse(ConnectionStatus.Connecting.refreshReconnects)
    }

    @Test
    fun ssdpPrefersPacketSource() {
        val msg = "NOTIFY * HTTP/1.1\r\nNT: urn:bambulab-com:device:3dprinter:1\r\nUSN: 01P00A000000001\r\n" +
            "Location: 203.0.113.9\r\nDevModel.bambu.com: C12\r\n\r\n"
        assertEquals("192.168.1.20", SsdpDiscovery.parse(msg, "192.168.1.20")!!.host)
        assertEquals("203.0.113.9", SsdpDiscovery.parse(msg, "")!!.host)
        val url = msg.replace("Location: 203.0.113.9", "Location: http://203.0.113.9:8080/desc.xml")
        assertNull(SsdpDiscovery.parse(url, ""))
    }
}
