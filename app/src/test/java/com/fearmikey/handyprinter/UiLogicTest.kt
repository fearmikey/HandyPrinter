package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.data.TempPreset
import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.ui.setup.isPlausibleHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    @Test
    fun tempPresetsRoundTrip() {
        val list = listOf(TempPreset("PLA Silk", 215, 55), TempPreset("ASA", 260, 100))
        assertEquals(list, TempPreset.fromJson(TempPreset.toJson(list)))
    }

    @Test
    fun tempPresetsClampAndRejectGarbage() {
        val parsed = TempPreset.fromJson("""[{"name":"Hot","nozzle":999,"bed":-5}]""")!!
        assertEquals(TempPreset("Hot", 300, 0), parsed.single())
        assertNull(TempPreset.fromJson("not json"))
        assertNull(TempPreset.fromJson(null))
        assertEquals(emptyList<TempPreset>(), TempPreset.fromJson("[]"))
    }

    @Test
    fun hostCheck() {
        assertTrue(isPlausibleHost("192.168.1.50"))
        assertTrue(isPlausibleHost("printer.local"))
        assertTrue(isPlausibleHost("simulator.invalid"))
        assertFalse(isPlausibleHost("192.168.1"))
        assertFalse(isPlausibleHost("192.168.1.300"))
        assertFalse(isPlausibleHost("192.168.1.50:8883"))
        assertFalse(isPlausibleHost("my printer"))
    }

    @Test
    fun connectionErrorMapping() {
        val host = "192.168.1.50"
        assertEquals(ConnectionError.Refused(4), ConnectionError.from(MqttAuthException(4), host, 8883))
        assertEquals(R.string.conn_error_wrong_code, ConnectionError.Refused(4).textRes)
        assertEquals(R.string.conn_error_not_authorized, ConnectionError.Refused(5).textRes)
        assertEquals(R.string.conn_error_refused, ConnectionError.Refused(3).textRes)
        assertEquals(ConnectionError.NoAnswer(host, 8883), ConnectionError.from(java.net.SocketTimeoutException(), host, 8883))
        assertEquals(ConnectionError.UnknownHost(host), ConnectionError.from(java.net.UnknownHostException(host), host, 8883))
        assertEquals(ConnectionError.Other("boom"), ConnectionError.from(java.io.IOException("boom"), host, 8883))
        assertEquals(ConnectionError.Other("EOFException"), ConnectionError.from(java.io.EOFException(), host, 8883))
    }
}
