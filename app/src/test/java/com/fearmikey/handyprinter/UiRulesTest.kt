package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.data.PrinterConfig
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.ui.common.parseInRange
import com.fearmikey.handyprinter.ui.files.FilesViewModel
import com.fearmikey.handyprinter.ui.printer.JobAction
import com.fearmikey.handyprinter.ui.printer.cameraStaleSeconds
import com.fearmikey.handyprinter.ui.printer.jobActionApplies
import com.fearmikey.handyprinter.ui.printer.showDoneAt
import com.fearmikey.handyprinter.ui.setup.PinCheck
import com.fearmikey.handyprinter.ui.setup.PrinterForm
import com.fearmikey.handyprinter.ui.setup.canSaveWithoutProbe
import com.fearmikey.handyprinter.ui.setup.checkPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure rules behind the UI fixes (dialogs, print card, add printer, uploads, camera). */
class UiRulesTest {
    @Test
    fun valueDialogRejectsOutOfRangeInsteadOfClamping() {
        assertEquals(215, parseInRange("215", 0..300))
        assertEquals(0, parseInRange("0", 0..300))
        assertNull(parseInRange("999", 0..300))
        assertNull(parseInRange("", 0..300))
        assertNull(parseInRange("121", 0..120))
    }

    @Test
    fun doneAtOnlyWhileTheJobMovesAndTheStateIsLive() {
        assertTrue(showDoneAt(GcodeState.RUNNING, 42, connected = true))
        assertFalse(showDoneAt(GcodeState.PAUSE, 42, connected = true))
        assertFalse(showDoneAt(GcodeState.RUNNING, 42, connected = false))
        assertFalse(showDoneAt(GcodeState.RUNNING, 0, connected = true))
        assertFalse(showDoneAt(GcodeState.FINISH, 42, connected = true))
    }

    @Test
    fun pauseAndStopQuestionsCloseWhenThePrinterGotThereFirst() {
        assertTrue(jobActionApplies(JobAction.PAUSE, GcodeState.RUNNING))
        assertFalse(jobActionApplies(JobAction.PAUSE, GcodeState.PAUSE))
        assertFalse(jobActionApplies(JobAction.PAUSE, GcodeState.FINISH))
        // A paused print can still be stopped.
        assertTrue(jobActionApplies(JobAction.STOP, GcodeState.PAUSE))
        assertFalse(jobActionApplies(JobAction.STOP, GcodeState.FINISH))
        assertFalse(jobActionApplies(JobAction.STOP, GcodeState.FAILED))
    }

    @Test
    fun certificateChangeIsReportedNotSavedSilently() {
        assertEquals(PinCheck.Ok("aa"), checkPin(null, "aa"))
        assertEquals(PinCheck.Ok("aa"), checkPin("aa", "aa"))
        assertEquals(PinCheck.Changed("aa", "bb"), checkPin("aa", "bb"))
    }

    @Test
    fun renameNeedsNoProbeOnlyWhenHostAndCodeAreUnchanged() {
        val cfg = PrinterConfig(id = "1", name = "Old", host = "10.0.0.5", serial = "S", accessCode = "12345678", certFingerprint = "fp")
        val form = PrinterForm(name = "New name", host = "10.0.0.5", accessCode = "12345678")
        assertTrue(canSaveWithoutProbe(cfg, form))
        assertFalse(canSaveWithoutProbe(cfg, form.copy(host = "10.0.0.6")))
        assertFalse(canSaveWithoutProbe(cfg, form.copy(accessCode = "87654321")))
        assertFalse(canSaveWithoutProbe(cfg.copy(certFingerprint = null), form))
        assertFalse(canSaveWithoutProbe(null, form))
    }

    @Test
    fun uploadAcceptsOnlyPrintableFilesWithSafeNames() {
        assertEquals("benchy.3mf", FilesViewModel.uploadName("benchy.3mf", null))
        assertEquals("benchy.gcode.3mf", FilesViewModel.uploadName("benchy.gcode.3mf", "application/octet-stream"))
        assertEquals("part.gcode", FilesViewModel.uploadName("part.gcode", null))
        assertNull(FilesViewModel.uploadName("notes.txt", "text/plain"))
        assertNull(FilesViewModel.uploadName(null, "application/octet-stream"))
        // CR/LF would inject FTP commands into STOR; slashes would leave the folder.
        assertEquals("a__DELE x.3mf", FilesViewModel.uploadName("a\r\nDELE x.3mf", null))
        assertEquals("evil.gcode", FilesViewModel.uploadName("../../evil.gcode", null))
    }

    @Test
    fun cameraIsMarkedStaleAfterThreeSecondsWithoutFrames() {
        assertNull(cameraStaleSeconds(0, 10_000)) // no frame yet: the "connecting" message shows instead
        assertNull(cameraStaleSeconds(10_000, 12_500))
        assertEquals(3L, cameraStaleSeconds(10_000, 13_000))
        assertEquals(20L, cameraStaleSeconds(10_000, 30_400))
    }
}
