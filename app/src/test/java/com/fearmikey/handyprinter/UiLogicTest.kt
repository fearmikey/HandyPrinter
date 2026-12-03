package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.data.TempPreset
import com.fearmikey.handyprinter.net.MqttAuthException
import com.fearmikey.handyprinter.printer.ConnectionError
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.fearmikey.handyprinter.ui.common.PreviewBackground
import com.fearmikey.handyprinter.ui.common.PreviewZoom
import com.fearmikey.handyprinter.ui.setup.isPlausibleHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    @Test
    fun previewZoomKeepsFocusAndEdges() {
        val box = Size(1000f, 2000f)
        // Square image fits the width: 1000x1000, centered vertically.
        val fitted = PreviewZoom.fittedSize(box, Size(512f, 512f))
        assertEquals(Size(1000f, 1000f), fitted)
        // Zooming 1x -> 2x about a point 200px right of center keeps that point fixed.
        val off = PreviewZoom.zoomAbout(Offset.Zero, 1f, 2f, Offset(200f, 0f))
        assertEquals(Offset(-200f, 0f), off)
        // At 2x the image is 2000 wide (500px slack each side) and exactly as tall as the box.
        assertEquals(Offset(-500f, 0f), PreviewZoom.clamp(Offset(-900f, 300f), 2f, fitted, box))
        // At 1x nothing can be panned.
        val still = PreviewZoom.clamp(Offset(50f, -50f), 1f, fitted, box)
        assertEquals(0f, still.x, 0.001f)
        assertEquals(0f, still.y, 0.001f)
    }

    @Test
    fun previewBackgroundContrastsWithFilament() {
        val black = 0xFF1A1A1A.toInt()
        val white = 0xFFEEEEEE.toInt()
        val bgBlack = PreviewBackground.backgroundFor(black)
        val bgWhite = PreviewBackground.backgroundFor(white)
        assertTrue(PreviewBackground.luminance(bgBlack) > 0.6) // light behind dark filament
        assertTrue(PreviewBackground.luminance(bgWhite) < 0.05) // dark behind light filament
        assertTrue(PreviewBackground.contrast(black, bgBlack) > 7)
        assertTrue(PreviewBackground.contrast(white, bgWhite) > 7)

        // Tinted toward the filament's hue: red filament -> background with more red than blue.
        val bgRed = PreviewBackground.backgroundFor(0xFFB00000.toInt())
        assertTrue((bgRed shr 16 and 0xFF) > (bgRed and 0xFF))

        // Transparent pixels are ignored; an empty render gives no color.
        val px = IntArray(100) { if (it < 50) 0x00FFFFFF else 0xFF202020.toInt() }
        assertEquals(0xFF202020.toInt(), PreviewBackground.averageOpaque(px))
        assertNull(PreviewBackground.averageOpaque(IntArray(100)))
    }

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
