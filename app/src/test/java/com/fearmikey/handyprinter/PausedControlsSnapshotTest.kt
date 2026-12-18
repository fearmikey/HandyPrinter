package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.ui.printer.ControlRules
import com.fearmikey.handyprinter.ui.printer.controlRules
import com.fearmikey.handyprinter.ui.printer.snapshotFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** Control tab rules while paused, and camera snapshot file names. */
class PausedControlsSnapshotTest {
    @Test
    fun pausedAllowsExtrudeAndTemperaturesButNotMotion() {
        assertEquals(
            ControlRules(motion = false, extrude = true, temperatures = true, gcode = false),
            controlRules(GcodeState.PAUSE, connected = true),
        )
    }

    @Test
    fun runningLocksEverythingInTheControlTab() {
        for (st in listOf(GcodeState.RUNNING, GcodeState.PREPARE, GcodeState.SLICING)) {
            assertEquals(st.name, ControlRules(false, false, false, false), controlRules(st, connected = true))
        }
    }

    @Test
    fun idleAllowsEverythingAndOfflineNothing() {
        for (st in listOf(GcodeState.IDLE, GcodeState.FINISH, GcodeState.FAILED)) {
            assertEquals(st.name, ControlRules(true, true, true, true), controlRules(st, connected = true))
        }
        for (st in GcodeState.entries) {
            assertEquals(st.name, ControlRules(false, false, false, false), controlRules(st, connected = false))
        }
    }

    @Test
    fun snapshotNamesAreSafeAndTimestamped() {
        val tz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val t = 1_797_523_505_000L // 2026-12-17 16:05:05 UTC
            assertEquals("HandyPrinter_P1S_Garage_20261217_160505.jpg", snapshotFileName("P1S Garage", t))
            assertEquals("HandyPrinter_a_b_20261217_160505.jpg", snapshotFileName("../a/b", t))
            assertEquals("HandyPrinter_20261217_160505.jpg", snapshotFileName("  ", t))
            assertTrue(snapshotFileName("x".repeat(100), t).length < 80)
        } finally {
            TimeZone.setDefault(tz)
        }
    }
}
