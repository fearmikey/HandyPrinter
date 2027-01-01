package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.printer.ErrorDescription
import com.fearmikey.handyprinter.printer.HmsAlert
import com.fearmikey.handyprinter.printer.HmsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** HMS / print error code formatting and the plain-language lookup in [HmsText]. */
class HmsTextTest {
    @Test
    fun attrAndCodeFormatAsTheHmsKey() {
        assertEquals("HMS_0700_2100_0002_0001", HmsText.hmsKey(0x07002100L, 0x00020001L))
        assertEquals("HMS_0C00_0300_0003_001B", HmsText.hmsKey(0x0C000300L, 0x0003001BL))
        // The report sends the words as JSON numbers; values above Int.MAX_VALUE must not go negative.
        assertEquals("HMS_FFFF_0000_8000_0001", HmsText.hmsKey(0xFFFF0000L, 0x80000001L))
        assertEquals("0700_2100_0002_0001", HmsAlert(0x07002100L, 0x00020001L).formatted)
        assertEquals("0300_400C", HmsText.printErrorKey(0x0300400CL))
    }

    @Test
    fun amsSlotAlertsNameUnitAndSlotAndShareOneText() {
        // AMS A slot 1 and AMS B slot 3 ran out: same text, different place.
        assertEquals(ErrorDescription(R.string.err_runout_ams, amsUnit = 0, amsSlot = 0), HmsText.describeHms(0x07002000L, 0x00020001L))
        assertEquals(ErrorDescription(R.string.err_runout_ams, amsUnit = 1, amsSlot = 2), HmsText.describeHms(0x07012200L, 0x00020001L))
        // AMS Lite uses module 0x12.
        assertEquals(ErrorDescription(R.string.err_ams_slot_empty, amsUnit = 0, amsSlot = 3), HmsText.describeHms(0x12002300L, 0x00020002L))
        // Unit-level alert (no slot): only the unit.
        assertEquals(ErrorDescription(R.string.err_ams_motor_overload, amsUnit = 2, amsSlot = null), HmsText.describeHms(0x07020100L, 0x00020002L))
        assertEquals("C", HmsText.amsLetter(2))
    }

    @Test
    fun amsOverloadNamesTheSlot() {
        // 0700_6000_0002_0001, reported by a P1S together with print_error 0700_8010.
        assertEquals(ErrorDescription(R.string.err_ams_overload, amsUnit = 0, amsSlot = 0), HmsText.describeHms(0x07006000L, 0x00020001L))
        assertEquals(ErrorDescription(R.string.err_ams_overload, amsUnit = 1, amsSlot = 3), HmsText.describeHms(0x07016300L, 0x00020001L))
        assertEquals(ErrorDescription(R.string.err_ams_overload, amsUnit = 0, amsSlot = 2), HmsText.describeHms(0x12001200L, 0x00020002L))
        assertEquals(R.string.err_ams_motor_overload, HmsText.describePrintError(0x07008010L)?.textRes)
        // External spool (unit FF): no AMS unit to name.
        assertNull(HmsText.describeHms(0x07FF6000L, 0x00020001L)?.amsUnit)
    }

    @Test
    fun amsFeedAlertsNameASlotOnlyWhenTheCodeDoes() {
        // 0x70 is any slot on P1/X1 firmware; 0x71..0x73 are slots 2..4.
        assertEquals(ErrorDescription(R.string.err_ams_feed, amsUnit = 0, amsSlot = null), HmsText.describeHms(0x07007000L, 0x00020002L))
        assertEquals(ErrorDescription(R.string.err_ams_feed, amsUnit = 0, amsSlot = 1), HmsText.describeHms(0x07007100L, 0x00020002L))
        // Part numbers that don't carry a slot are left alone.
        assertEquals(ErrorDescription(R.string.err_ams_connection, amsUnit = 0, amsSlot = null), HmsText.describeHms(0x07005000L, 0x00020001L))
        assertNull(HmsText.describeHms(0x07006400L, 0x00020001L))
    }

    @Test
    fun sameCodeDiffersBetweenAmsAndAmsLite() {
        assertEquals(R.string.err_ams_tube, HmsText.describeHms(0x07002000L, 0x00020006L)?.textRes)
        assertEquals(R.string.err_extrusion, HmsText.describeHms(0x12002000L, 0x00020006L)?.textRes)
    }

    @Test
    fun printerAlertsMapToText() {
        assertEquals(R.string.err_hotend_fan, HmsText.describeHms(0x03000300L, 0x00010001L)?.textRes)
        assertEquals(R.string.err_nozzle_clog, HmsText.describeHms(0x03001A00L, 0x00020002L)?.textRes)
        assertEquals(R.string.err_front_cover, HmsText.describeHms(0x03001200L, 0x00020001L)?.textRes)
        assertEquals(R.string.err_spaghetti, HmsText.describeHms(0x0C000300L, 0x00030008L)?.textRes)
        assertEquals(R.string.err_first_layer, HmsText.describeHms(0x0C000300L, 0x00030007L)?.textRes)
        // Heater faults: every fatal code of the family means the same thing.
        assertEquals(R.string.err_bed_temp, HmsText.describeHms(0x03000100L, 0x00010006L)?.textRes)
        assertEquals(R.string.err_nozzle_temp, HmsText.describeHms(0x03000200L, 0x00010003L)?.textRes)
        // Non-AMS codes carry no slot.
        assertNull(HmsText.describeHms(0x03000300L, 0x00010001L)?.amsUnit)
    }

    @Test
    fun authorizationAlertIsExplained() {
        // One source for the explanation: the alerts card shows it like any other code.
        assertEquals(R.string.err_command_rejected, HmsText.describeHms(0x05000500L, 0x00010007L)?.textRes)
    }

    @Test
    fun unknownCodesHaveNoText() {
        assertNull(HmsText.describeHms(0x0C001000L, 0x00020001L)) // the simulator's made-up alert
        assertNull(HmsText.describeHms(0x03000100L, 0x00030008L)) // same module, other severity
        assertNull(HmsText.describePrintError(0x0C004001L))
        assertNull(HmsText.describePrintError(0))
    }

    @Test
    fun printErrorsMapToTextAcrossAmsUnits() {
        assertEquals(R.string.err_cancelled, HmsText.describePrintError(0x0300400CL)?.textRes)
        assertEquals(R.string.err_runout_spool, HmsText.describePrintError(0x03008004L)?.textRes)
        assertEquals(R.string.err_nozzle_clog, HmsText.describePrintError(0x03008016L)?.textRes)
        assertEquals(R.string.err_spaghetti, HmsText.describePrintError(0x0C008002L)?.textRes)
        assertEquals(R.string.err_door_open, HmsText.describePrintError(0x0300800FL)?.textRes)
        // 07xx = AMS unit xx (FF = external path), 12xx = AMS Lite: one entry each.
        assertEquals(R.string.err_runout_ams, HmsText.describePrintError(0x07008011L)?.textRes)
        assertEquals(R.string.err_runout_ams, HmsText.describePrintError(0x07038011L)?.textRes)
        assertEquals(R.string.err_ams_feed, HmsText.describePrintError(0x07FF8005L)?.textRes)
        assertEquals(R.string.err_ams_retract, HmsText.describePrintError(0x12018004L)?.textRes)
        assertEquals(R.string.err_extrusion, HmsText.describePrintError(0x07028007L)?.textRes)
    }

    @Test
    fun amsUnitLetters() {
        assertEquals("A", HmsText.amsLetter(0))
        assertEquals("D", HmsText.amsLetter(3))
        // AMS HT ids start at 128, far past Z.
        assertEquals("129", HmsText.amsLetter(128))
    }
}
