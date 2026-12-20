package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.net.FtpsClient
import com.fearmikey.handyprinter.net.JpegCameraStream
import com.fearmikey.handyprinter.printer.CommandAck
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.HmsAlert
import com.fearmikey.handyprinter.printer.ReportParser
import com.fearmikey.handyprinter.printer.SpeedLevel
import com.fearmikey.handyprinter.ui.send.SendFileViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProtocolTest {
    @Test
    fun sharedFileNames() {
        fun name(raw: String?, mime: String?) = SendFileViewModel.printableName(raw, mime)
        assertEquals("benchy.gcode.3mf", name("benchy.gcode.3mf", "application/octet-stream"))
        assertEquals("part.GCODE", name("part.GCODE", null))
        assertEquals("model.3mf", name(null, "model/3mf"))
        assertEquals("cube.gcode", name("cube", "text/x.gcode"))
        assertEquals("evil.3mf", name("../../evil.3mf", null))
        assertEquals("a_b.3mf", name("a:b.3mf", null))
        assertNull(name("photo.jpg", "application/octet-stream"))
        assertNull(name("noext", "application/octet-stream"))
    }

    @Test
    fun parsesUnixListLines() {
        val f = FtpsClient.parseListLine("-rw-r--r--    1 0        0        1234567 Mar 04 12:30 my part v2.3mf", "/cache")
        assertNotNull(f)
        assertEquals("my part v2.3mf", f!!.name)
        assertEquals("/cache/my part v2.3mf", f.path)
        assertEquals(1234567L, f.size)
        assertEquals(false, f.isDirectory)

        val d = FtpsClient.parseListLine("drwxr-xr-x    2 0        0            4096 Jan  1  2024 timelapse", "")
        assertEquals(true, d!!.isDirectory)
        assertEquals("/timelapse", d.path)
        assertNull(FtpsClient.parseListLine("total 12", ""))
    }

    @Test
    fun cameraAuthPacketLayout() {
        val p = JpegCameraStream.authPacket("12345678")
        assertEquals(80, p.size)
        val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x40, b.int)
        assertEquals(0x3000, b.int)
        assertEquals("bblp", String(p, 16, 4))
        assertEquals(0, p[20].toInt())
        assertEquals("12345678", String(p, 48, 8))
    }

    @Test
    fun fanSpeedToPercent() {
        assertEquals(0, ReportParser.fanPercent("0"))
        assertEquals(100, ReportParser.fanPercent("15"))
        assertEquals(50, ReportParser.fanPercent("8"))
        assertEquals(0, ReportParser.fanPercent(null))
    }

    @Test
    fun hmsFormatting() {
        val h = HmsAlert(attr = 0x0300_0100L, code = 0x0001_0007L)
        assertEquals("0300_0100_0001_0007", h.formatted)
        assertEquals(R.string.hms_severity_fatal, h.severityRes)
        assertEquals(R.string.hms_module_motion, h.moduleRes)
        assertTrue(!h.isCommandRejected)

        val auth = HmsAlert(attr = 0x0500_0500L, code = 0x0001_0007L)
        assertEquals("0500_0500_0001_0007", auth.formatted)
        assertTrue(auth.isCommandRejected)
    }

    @Test
    fun reportsCommandAcks() {
        val seen = mutableListOf<CommandAck>()
        val parser = ReportParser { seen += it }
        parser.onMessage("""{"print":{"command":"push_status","result":"fail"}}""")
        parser.onMessage("""{"print":{"command":"gcode_line","sequence_id":"7"}}""")
        assertTrue(seen.isEmpty())

        parser.onMessage("""{"print":{"command":"gcode_line","sequence_id":"7","result":"success","reason":"success"}}""")
        assertEquals(CommandAck("gcode_line", "7", ok = true, reason = null, needsDeveloperMode = false), seen.single())

        parser.onMessage("""{"print":{"command":"gcode_line","sequence_id":8,"result":"failed","reason":"mqtt message verify failed"}}""")
        assertEquals(CommandAck("gcode_line", "8", ok = false, reason = "mqtt message verify failed", needsDeveloperMode = true), seen.last())

        parser.onMessage("""{"system":{"command":"ledctrl","result":"fail"}}""")
        assertEquals(CommandAck("ledctrl", "", ok = false, reason = null, needsDeveloperMode = false), seen.last())

        // HMS arrives in status pushes and is parsed into state, not reported as an ack.
        val s = parser.onMessage("""{"print":{"command":"push_status","hms":[{"attr":83887360,"code":65543}]}}""")!!
        assertTrue(s.hms.single().isCommandRejected)
        assertEquals(3, seen.size)
    }

    @Test
    fun mergesIncrementalReports() {
        val parser = ReportParser()
        val full = """{"print":{"command":"push_status","gcode_state":"RUNNING","mc_percent":10,
            |"nozzle_temper":219.5,"nozzle_target_temper":220,"bed_temper":60,"bed_target_temper":60,
            |"spd_lvl":3,"subtask_name":"benchy","layer_num":5,"total_layer_num":100,
            |"ams":{"tray_now":"1","ams":[{"id":"0","humidity":"4","temp":"24.5",
            |"tray":[{"id":"0","tray_type":"PLA","tray_color":"FF0000FF","remain":80},
            |{"id":"1","tray_type":"PETG","tray_color":"00FF00FF","remain":-1}]}]},
            |"lights_report":[{"node":"chamber_light","mode":"on"}]}}""".trimMargin()
        val s1 = parser.onMessage(full)!!
        assertEquals(GcodeState.RUNNING, s1.gcodeState)
        assertEquals(SpeedLevel.SPORT, s1.speed)
        assertEquals(1, s1.ams.trayNow)
        assertEquals("PETG", s1.ams.units[0].trays[1].type)
        assertEquals(true, s1.chamberLight)

        // P1-style delta: only changed fields
        val s2 = parser.onMessage("""{"print":{"command":"push_status","mc_percent":11,"layer_num":6}}""")!!
        assertEquals(11, s2.progress)
        assertEquals(6, s2.layer)
        assertEquals("benchy", s2.taskName)
        assertEquals(220f, s2.nozzleTarget)

        // Command acks don't disturb state
        assertNull(parser.onMessage("""{"print":{"command":"gcode_line","result":"success"}}"""))
    }

    @Test
    fun activeStates() {
        assertTrue(GcodeState.parse("PAUSE").isActive)
        assertEquals(GcodeState.IDLE, GcodeState.parse(""))
        assertEquals(GcodeState.UNKNOWN, GcodeState.parse("WEIRD"))
    }
}
