package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.net.FtpException
import com.fearmikey.handyprinter.printer.ConnectionError
import com.fearmikey.handyprinter.printer.ConnectionStatus
import com.fearmikey.handyprinter.printer.GcodeState
import com.fearmikey.handyprinter.printer.PrinterState
import com.fearmikey.handyprinter.ui.files.FilesViewModel
import com.fearmikey.handyprinter.ui.printer.LastUpdate
import com.fearmikey.handyprinter.ui.printer.lastUpdateAge
import com.fearmikey.handyprinter.ui.printer.printEndedByUser
import com.fearmikey.handyprinter.ui.printer.statusLabelRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketException
import javax.net.ssl.SSLException

/** UI wiring that uses the connection core's staleness, stop and error information. */
class QaFollowupsTest {
    @Test
    fun lastUpdateAgePicksAReadableUnit() {
        val now = 1_800_000_000_000L
        assertNull(lastUpdateAge(0L, now))
        assertEquals(LastUpdate(5, LastUpdate.Unit.SECONDS), lastUpdateAge(now - 5_400, now))
        assertEquals(LastUpdate(59, LastUpdate.Unit.SECONDS), lastUpdateAge(now - 59_999, now))
        assertEquals(LastUpdate(2, LastUpdate.Unit.MINUTES), lastUpdateAge(now - 125_000, now))
        assertEquals(LastUpdate(3, LastUpdate.Unit.HOURS), lastUpdateAge(now - 3 * 3_600_000L - 1, now))
        // Clock moved backwards: never a negative age.
        assertEquals(LastUpdate(0, LastUpdate.Unit.SECONDS), lastUpdateAge(now + 4_000, now))
    }

    @Test
    fun aUserStopIsNotShownAsAFailure() {
        val cancelled = PrinterState(gcodeState = GcodeState.FAILED, printError = PrinterState.PRINT_ERROR_CANCELLED, jobKey = "a")
        assertTrue(printEndedByUser(cancelled, stopRequestedFor = null))
        val otherCode = PrinterState(gcodeState = GcodeState.FAILED, printError = 0x0C004001L, jobKey = "a")
        assertFalse(printEndedByUser(otherCode, stopRequestedFor = null))
        // Stop pressed in this app for this job: whatever code the firmware reports, it's a stop.
        assertTrue(printEndedByUser(otherCode, stopRequestedFor = "a"))
        assertFalse(printEndedByUser(otherCode, stopRequestedFor = "previous job"))
        assertFalse(printEndedByUser(cancelled.copy(gcodeState = GcodeState.RUNNING), stopRequestedFor = "a"))
    }

    @Test
    fun aRejectedSerialIsNotLabelledReconnecting() {
        assertEquals(
            R.string.printer_status_serial_rejected,
            statusLabelRes(ConnectionStatus.Failed(ConnectionError.SubscribeRejected("01P00A000000009"), retrying = false)),
        )
        assertEquals(
            R.string.printer_status_failed,
            statusLabelRes(ConnectionStatus.Failed(ConnectionError.Closed, retrying = false)),
        )
        assertEquals(
            R.string.printer_status_reconnecting,
            statusLabelRes(ConnectionStatus.Failed(ConnectionError.NoReports, retrying = true)),
        )
        assertEquals(R.string.printer_status_connected, statusLabelRes(ConnectionStatus.Connected))
    }

    @Test
    fun storageErrorsMapToFriendlyConnectionErrors() {
        assertEquals(ConnectionError.Closed, FilesViewModel.storageError(SocketException("Socket closed"), "10.0.0.5"))
        assertEquals(ConnectionError.Closed, FilesViewModel.storageError(SSLException("connection closed"), "10.0.0.5"))
        // EngineTlsChannel / FtpsClient report a dropped connection as a plain IOException.
        assertEquals(ConnectionError.Closed, FilesViewModel.storageError(java.io.IOException("Connection closed during TLS handshake"), "10.0.0.5"))
        assertEquals(ConnectionError.Closed, FilesViewModel.storageError(java.io.IOException("FTP control connection closed"), "10.0.0.5"))
        assertEquals(ConnectionError.FtpLoginRejected, FilesViewModel.storageError(FtpException(530, "530 Login incorrect"), "10.0.0.5"))
        assertEquals(
            ConnectionError.NoAnswer("10.0.0.5", 990),
            FilesViewModel.storageError(java.net.SocketTimeoutException("timeout"), "10.0.0.5"),
        )
    }
}
